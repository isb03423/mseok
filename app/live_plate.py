"""최신 카메라 프레임에서 탐지 영상을 만들고 이벤트에 따라 OCR을 실행한다."""

import json
import logging
import os
import re
from collections.abc import Iterator
from contextlib import contextmanager
from dataclasses import dataclass
from datetime import datetime
from http.client import HTTPException as UpstreamHttpError
from math import isfinite
from queue import Empty, Full, Queue
from threading import Event, Lock, Thread
from time import monotonic
from typing import Annotated, Any
from urllib.parse import urljoin
from urllib.request import Request as UpstreamRequest

from fastapi import APIRouter, Depends, HTTPException, Path, Request
from pydantic import BaseModel, Field

from app.camera_stream import KST, PLAYBACK_IDLE_SECONDS, CameraStream, capture_frames, get_camera_stream
from app.field import _success, authenticate, provider_call, provider_opener
from providers.plate_ocr import InferenceBusy, PlateInference

LOG = logging.getLogger(__name__)
FRAME_MAX_AGE_SECONDS = 1.0
JOB_WAIT_SECONDS = 0.15
SENSOR_TIMEOUT_SECONDS = 0.7
SENSOR_TRIGGER_MAX_AGE_SECONDS = 1.0
MAX_SENSOR_RESPONSE_BYTES = 4096
TRIGGER_ID_PATTERN = r"^[0-9a-f]{32}$"
AUTOMATIC_QUEUE_SIZE = 16
RETRY_SECONDS = 1.0

router = APIRouter(prefix="/internal/cameras", dependencies=[Depends(authenticate)])


class RecognitionRequest(BaseModel):
    triggerId: Annotated[str | None, Field(pattern=TRIGGER_ID_PATTERN)] = None


@dataclass(frozen=True)
class SensorReading:
    distance_m: float
    trigger_id: str | None


def parse_sensor(raw: bytes) -> SensorReading | None:
    data = json.loads(raw)
    if not isinstance(data, dict):
        return None
    distance = data.get("distanceM")
    if isinstance(distance, bool) or not isinstance(distance, (int, float)) or not isfinite(distance) or distance < 0:
        return None
    trigger_id = data.get("recognitionTriggerId")
    valid_trigger = trigger_id if isinstance(trigger_id, str) and re.fullmatch(TRIGGER_ID_PATTERN, trigger_id) else None
    return SensorReading(float(distance), valid_trigger)


def sensor_events(url: str, stop: Event) -> Iterator[SensorReading | None]:
    request = UpstreamRequest(url, headers={"Accept": "text/event-stream"})
    with provider_opener.open(request, timeout=SENSOR_TIMEOUT_SECONDS) as response:
        if response.headers.get_content_type() != "text/event-stream":
            raise OSError("Invalid sensor stream")
        data = bytearray()
        while not stop.is_set():
            line = response.readline(MAX_SENSOR_RESPONSE_BYTES + 1)
            if not line:
                return
            if len(line) > MAX_SENSOR_RESPONSE_BYTES or not line.endswith(b"\n"):
                raise ValueError("Invalid SSE line")
            line = line.rstrip(b"\r\n")
            if not line:
                if data:
                    yield parse_sensor(bytes(data))
                    data.clear()
            elif line.startswith(b"data:"):
                data.extend(line[5:].lstrip(b" ") + b"\n")
                if len(data) > MAX_SENSOR_RESPONSE_BYTES:
                    raise ValueError("Sensor event too large")


@dataclass(frozen=True)
class CameraFrame:
    jpeg: bytes
    captured_at: datetime
    received_at: float


class LivePlateDetection:
    def __init__(self, inference: PlateInference) -> None:
        self.inference = inference
        self.stop = Event()
        self.ocr_lock = Lock()
        self.latest: CameraFrame | None = None
        self.processed: tuple[float, bytes] | None = None
        self.sensor_snapshot: tuple[float, str, SensorReading | None] = (0, "WAITING", None)
        self.automatic_result: tuple[str, dict[str, Any]] | None = None
        self.automatic_jobs: Queue[tuple[str, CameraFrame]] = Queue(maxsize=AUTOMATIC_QUEUE_SIZE)
        self.last_queued_trigger: str | None = None

    def status(self) -> dict[str, object]:
        processed = self.processed
        updated_at, status, reading = self.sensor_snapshot
        if status == "AVAILABLE" and monotonic() - updated_at >= SENSOR_TRIGGER_MAX_AGE_SECONDS:
            status, reading = "OFFLINE", None
        trigger_id = reading.trigger_id if reading else None
        result = self.automatic_result
        return {
            "annotated": True,
            "videoStalled": processed is None or monotonic() - processed[0] >= PLAYBACK_IDLE_SECONDS,
            "recognitionTriggerId": trigger_id,
            "recognitionReady": bool(trigger_id and result and result[0] == trigger_id),
            "ultrasonic": {
                "status": status,
                "distanceM": reading.distance_m if reading else None,
                "detected": bool(reading and reading.trigger_id),
            },
        }

    def active_trigger(self) -> str | None:
        timestamp, _, reading = self.sensor_snapshot
        return reading.trigger_id if reading and monotonic() - timestamp < SENSOR_TRIGGER_MAX_AGE_SECONDS else None

    def run_sensor(self, url: str) -> None:
        warned_trigger = None
        warned_connection = False
        while not self.stop.is_set():
            try:
                for reading in sensor_events(url, self.stop):
                    warned_connection = False
                    self.sensor_snapshot = (monotonic(), "AVAILABLE" if reading else "NO_MEASUREMENT", reading)
                    trigger_id = reading.trigger_id if reading else None
                    if trigger_id is None or trigger_id == self.last_queued_trigger:
                        continue
                    frame = self.latest
                    if frame is None or monotonic() - frame.received_at > FRAME_MAX_AGE_SECONDS:
                        if warned_trigger != trigger_id:
                            LOG.warning("초음파 감지 후 카메라 프레임을 기다리고 있습니다.")
                            warned_trigger = trigger_id
                        continue
                    try:
                        self.automatic_jobs.put_nowait((trigger_id, frame))
                    except Full:
                        if warned_trigger != trigger_id:
                            LOG.warning("자동 번호판 인식 대기열이 가득 찼습니다.")
                            warned_trigger = trigger_id
                        continue
                    self.last_queued_trigger = trigger_id
                if not self.stop.is_set():
                    raise OSError("Sensor stream ended")
            except (OSError, UpstreamHttpError, ValueError):
                self.sensor_snapshot = (monotonic(), "OFFLINE", None)
                if not warned_connection:
                    LOG.warning("초음파 센서에 연결할 수 없습니다. 다시 연결합니다.")
                    warned_connection = True
                self.stop.wait(RETRY_SECONDS)

    def run_automatic(self, camera: CameraStream) -> None:
        while not self.stop.is_set():
            try:
                trigger_id, frame = self.automatic_jobs.get(timeout=JOB_WAIT_SECONDS)
            except Empty:
                continue
            try:
                self.process_automatic(camera, trigger_id, frame)
            finally:
                self.automatic_jobs.task_done()

    def process_automatic(self, camera: CameraStream, trigger_id: str, frame: CameraFrame) -> None:
        result = None
        while not self.stop.is_set():
            try:
                with self.ocr_lock:
                    if self.automatic_result is not None and self.automatic_result[0] == trigger_id:
                        result = self.automatic_result[1]
                    else:
                        result = self.recognize_frame(frame, f"ultrasonic-{camera.camera_id}-{trigger_id}")
                        self.automatic_result = (trigger_id, result)
                break
            except HTTPException as error:
                LOG.warning("초음파 번호판 인식 연계 실패. HTTP %d", error.status_code)
                self.stop.wait(RETRY_SECONDS)
        if result is None:
            return
        payload = json.dumps(
            {
                "facilityId": camera.facility_id,
                "cameraCode": camera.camera_code,
                "detectedAt": result["detectedAt"],
                "recognitionResult": result["status"],
                "plateNumber": result["plateNumber"],
                "detectionConfidence": result["detectionConfidence"],
                "ocrConfidence": result["ocrConfidence"],
                "eventKey": result["eventKey"],
            }
        ).encode()
        while not self.stop.is_set():
            try:
                provider_call(
                    "BACKEND", "/internal/plate-events", "POST", payload, service_key=os.getenv("FIELD_SERVICE_KEY", "")
                )
                LOG.info("초음파 번호판 인식 이벤트 저장 완료")
                return
            except HTTPException as error:
                # 같은 이벤트 키와 결과를 재전송하여 DB 중복 저장 및 OCR 재호출을 막습니다.
                LOG.warning("초음파 인식 이벤트 저장 실패. HTTP %d", error.status_code)
                if error.status_code in {400, 401, 403, 404, 413, 415, 422}:
                    return
                self.stop.wait(RETRY_SECONDS)

    def offer(self, jpeg: bytes) -> None:
        # 영상 전송을 기다리게 하지 않고 탐지와 버튼 요청에 같은 최신 프레임을 제공합니다.
        self.latest = CameraFrame(jpeg, datetime.now(KST), monotonic())

    def run_detection(self) -> None:
        warned = False
        processed = None
        while not self.stop.wait(0.01):
            frame = self.latest
            if frame is None or frame is processed or monotonic() - frame.received_at > FRAME_MAX_AGE_SECONDS:
                continue
            processed = frame
            try:
                self.process_detection(frame)
                warned = False
            except HTTPException as error:
                if not warned:
                    LOG.warning("카메라 번호판 탐지 연계에 실패했습니다. HTTP %d", error.status_code)
                    warned = True

    def process_detection(self, frame: CameraFrame) -> None:
        try:
            jpeg = self.inference.annotate(frame.jpeg)
        except (RuntimeError, ValueError, TypeError, IndexError, AttributeError, OSError):
            # A damaged camera frame or a failed inference must not stop future frames.
            raise HTTPException(503, "카메라 번호판 탐지에 실패했습니다.") from None
        if jpeg is not None:
            self.processed = (monotonic(), jpeg)

    def recognize(self, camera_id: int, trigger_id: str | None = None) -> dict[str, Any]:
        if trigger_id is not None:
            # 초음파 감지 건은 자동 인식 스레드가 맡고, 브라우저 요청은 같은 결과를 사용합니다.
            result = self.automatic_result
            if result is not None and result[0] == trigger_id:
                return result[1]
            return {"status": "BUSY" if trigger_id == self.active_trigger() else "TRIGGER_EXPIRED"}
        frame = self.latest
        if frame is None or monotonic() - frame.received_at > FRAME_MAX_AGE_SECONDS:
            return {"status": "NO_FRAME"}
        # 동시 요청은 대기시키지 않아 버튼을 누른 시점과 다른 번호판을 읽는 일을 방지합니다.
        if not self.ocr_lock.acquire(blocking=False):
            return {"status": "BUSY"}
        try:
            captured_at = frame.captured_at.isoformat()
            return self.recognize_frame(frame, f"manual-{camera_id}-{captured_at}")
        finally:
            self.ocr_lock.release()

    def recognize_frame(self, frame: CameraFrame, event_key: str) -> dict[str, Any]:
        try:
            result = self.inference.recognize(frame.jpeg)
        except InferenceBusy:
            raise HTTPException(503, "번호판 모델이 사용 중입니다.") from None
        except (RuntimeError, ValueError, TypeError, IndexError, AttributeError, OSError):
            raise HTTPException(503, "번호판 글자 인식에 실패했습니다.") from None
        status = result.get("status")
        if status not in {"SUCCESS", "LOW_CONFIDENCE", "FAIL"}:
            raise HTTPException(502, "번호판 인식 결과가 올바르지 않습니다.")
        return {
            "status": status,
            "plateNumber": result.get("plateNumber"),
            "detectionConfidence": result.get("detectionConfidence"),
            "ocrConfidence": result.get("ocrConfidence"),
            "detectedAt": frame.captured_at.isoformat(),
            "eventKey": event_key,
        }


@router.post("/{cameraId}/plate-recognitions")
def recognize_camera(
    cameraId: Annotated[int, Path(gt=0)], request: Request, payload: RecognitionRequest | None = None
) -> dict[str, Any]:
    camera = get_camera_stream(request)
    if camera is None or camera.camera_id != cameraId:
        raise HTTPException(404, "카메라를 찾을 수 없습니다.")
    detection: LivePlateDetection | None = request.app.state.live_plate_detection
    if detection is None:
        raise HTTPException(503, "카메라 번호판 글자 인식 서비스가 설정되지 않았습니다.")
    return _success(detection.recognize(cameraId, payload.triggerId if payload else None))


@contextmanager
def live_plate_detection(
    camera: CameraStream | None, inference: PlateInference | None
) -> Iterator[LivePlateDetection | None]:
    if camera is None or inference is None:
        yield None
        return

    detection = LivePlateDetection(inference)
    workers = [
        Thread(target=capture_frames, args=(camera, detection.stop), name="camera-capture"),
        Thread(target=detection.run_detection, name="live-plate-detection"),
    ]
    if os.getenv("BACKEND_BASE_URL") and os.getenv("FIELD_SERVICE_KEY"):
        workers.extend(
            [
                Thread(
                    target=detection.run_sensor,
                    args=(urljoin(camera.source, "distance/stream"),),
                    name="ultrasonic-sensor",
                ),
                Thread(target=detection.run_automatic, args=(camera,), name="ultrasonic-recognition"),
            ]
        )
    camera.on_jpeg = detection.offer
    camera.status = detection.status
    camera.processed_frame = lambda: detection.processed
    for worker in workers:
        worker.start()
    try:
        yield detection
    finally:
        detection.stop.set()
        for worker in workers:
            worker.join()
        camera.on_jpeg = None
        camera.status = None
        camera.processed_frame = None
