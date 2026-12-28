"""최신 카메라 프레임에서 탐지 영상을 만들고 이벤트에 따라 OCR을 실행한다."""

import json
import logging
import os
import re
from collections.abc import Iterator
from contextlib import contextmanager
from dataclasses import dataclass, field
from datetime import datetime
from hashlib import sha256
from http.client import HTTPException as UpstreamHttpError
from itertools import count
from math import isfinite
from queue import Empty, SimpleQueue
from threading import Event, Lock, Thread
from time import monotonic
from typing import Annotated, Any
from urllib.parse import urljoin
from urllib.request import Request as UpstreamRequest

from fastapi import APIRouter, Depends, HTTPException, Path, Request
from pydantic import BaseModel, Field

from app.camera_stream import (
    CAMERA_READ_TIMEOUT,
    KST,
    MAX_MJPEG_PART_BYTES,
    PLAYBACK_IDLE_SECONDS,
    CameraStream,
    capture_frames,
    get_camera_stream,
)
from app.field import _success, authenticate, provider_call, provider_opener
from providers.plate_ocr import InferenceBusy, PlateInference

LOG = logging.getLogger(__name__)
FRAME_MAX_AGE_SECONDS = 1.0
JOB_WAIT_SECONDS = 0.15
SENSOR_TIMEOUT_SECONDS = 0.7
SENSOR_TRIGGER_MAX_AGE_SECONDS = 1.0
MAX_SENSOR_RESPONSE_BYTES = 4096
TRIGGER_ID_PATTERN = r"^[0-9a-f]{32}$"
RETRY_SECONDS = 1.0
FINAL_FRAME_ATTEMPTS = 3
COLLECTING_MIN_DISTANCE_M = 0.10
COLLECTING_MAX_DISTANCE_M = 0.20

router = APIRouter(prefix="/internal/cameras", dependencies=[Depends(authenticate)])


class RecognitionRequest(BaseModel):
    triggerId: Annotated[str | None, Field(pattern=TRIGGER_ID_PATTERN)] = None


@dataclass(frozen=True)
class SensorReading:
    distance_m: float
    trigger_id: str | None
    phase: str | None = None
    final_at: datetime | None = None


def parse_sensor(raw: bytes) -> SensorReading | None:
    data = json.loads(raw)
    if not isinstance(data, dict):
        return None
    distance = data.get("distanceM")
    if isinstance(distance, bool) or not isinstance(distance, (int, float)) or not isfinite(distance) or distance < 0:
        return None
    trigger_id = data.get("recognitionTriggerId")
    valid_trigger = trigger_id if isinstance(trigger_id, str) and re.fullmatch(TRIGGER_ID_PATTERN, trigger_id) else None
    phase = data.get("recognitionPhase")
    valid_phase = phase if valid_trigger and phase in ("COLLECTING", "PAUSED", "FINAL") else None
    final_at = None
    if valid_phase == "FINAL" and isinstance(data.get("recognitionFinalAt"), str):
        try:
            timestamp = datetime.fromisoformat(data["recognitionFinalAt"])
            if timestamp.tzinfo is not None:
                final_at = timestamp.astimezone(KST)
        except (ValueError, OverflowError):
            pass  # 촬영 시각이 올바르지 않아도 감지 ID로 마지막 JPEG를 요청합니다.
    return SensorReading(float(distance), valid_trigger, valid_phase, final_at)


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
    sequence: int = 0


def confidence_rank(result: dict[str, Any]) -> tuple[float, float]:
    ocr = result["ocrConfidence"]
    detection = result["detectionConfidence"]
    return (ocr if ocr is not None else -1, detection if detection is not None else -1)


@dataclass
class RecognitionCycle:
    trigger_id: str
    facility_id: int
    collecting_after: int | None = None
    final_at: datetime | None = None
    last_checked_sequence: int = 0
    seen_frames: set[bytes] = field(default_factory=set)
    votes: dict[str, tuple[int, dict[str, Any]]] = field(default_factory=dict)
    fallback: dict[str, Any] | None = None
    result: dict[str, Any] | None = None

    def record(self, result: dict[str, Any]) -> None:
        plate = result["plateNumber"]
        if plate and result["status"] in ("SUCCESS", "LOW_CONFIDENCE"):
            count, best = self.votes.get(plate, (0, result))
            self.votes[plate] = (count + 1, max((best, result), key=confidence_rank))
        elif (
            self.fallback is None
            or result["status"] == "LOW_CONFIDENCE"
            and (
                self.fallback["status"] != "LOW_CONFIDENCE" or confidence_rank(result) > confidence_rank(self.fallback)
            )
        ):
            self.fallback = result

    def select(self, event_key: str) -> dict[str, Any]:
        if self.votes:
            _, selected = max(self.votes.values(), key=lambda vote: (vote[0], confidence_rank(vote[1])))
        else:
            selected = self.fallback or {
                "status": "FAIL",
                "plateNumber": None,
                "detectionConfidence": None,
                "ocrConfidence": None,
            }
        return {**selected, "eventKey": event_key, "detectedAt": (self.final_at or datetime.now(KST)).isoformat()}


def fetch_final_frame(source: str, trigger_id: str) -> bytes:
    url = urljoin(source, f"/recognition/{trigger_id}/final-frame")
    request = UpstreamRequest(url, headers={"Accept": "image/jpeg"})
    with provider_opener.open(request, timeout=CAMERA_READ_TIMEOUT) as response:
        if response.headers.get_content_type() != "image/jpeg":
            raise ValueError("Invalid final-frame content type")
        jpeg = response.read(MAX_MJPEG_PART_BYTES + 1)
    if len(jpeg) > MAX_MJPEG_PART_BYTES or not jpeg.startswith(b"\xff\xd8") or not jpeg.endswith(b"\xff\xd9"):
        raise ValueError("Invalid final-frame JPEG")
    return jpeg


class LivePlateDetection:
    def __init__(self, inference: PlateInference, camera: CameraStream) -> None:
        self.inference = inference
        self.camera = camera
        self.stop = Event()
        self.ocr_lock = Lock()
        self.frame_sequence = count(1)
        self.latest: CameraFrame | None = None
        self.processed: tuple[float, bytes] | None = None
        self.sensor_snapshot: tuple[float, str, SensorReading | None] = (0, "WAITING", None)
        self.cycle: RecognitionCycle | None = None
        self.finalized_triggers: set[str] = set()
        # 일반 영상은 latest 한 장만 유지하고, 반드시 처리할 차량별 마지막 촬영만 대기시킵니다.
        self.final_requests: SimpleQueue[RecognitionCycle] = SimpleQueue()
        self.final_frames: SimpleQueue[tuple[RecognitionCycle, bytes | None]] = SimpleQueue()
        self.storage_jobs: SimpleQueue[tuple[RecognitionCycle, dict[str, Any]]] = SimpleQueue()

    def status(self) -> dict[str, object]:
        processed = self.processed
        updated_at, status, reading = self.sensor_snapshot
        if status == "AVAILABLE" and monotonic() - updated_at >= SENSOR_TRIGGER_MAX_AGE_SECONDS:
            status, reading = "OFFLINE", None
        trigger_id = reading.trigger_id if reading else None
        cycle = self.cycle
        return {
            "annotated": True,
            "videoStalled": processed is None or monotonic() - processed[0] >= PLAYBACK_IDLE_SECONDS,
            "recognitionTriggerId": trigger_id,
            "recognitionReady": bool(trigger_id and cycle and cycle.trigger_id == trigger_id and cycle.result),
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
        warned_connection = False
        while not self.stop.is_set():
            try:
                for reading in sensor_events(url, self.stop):
                    warned_connection = False
                    self.update_sensor(reading)
                if not self.stop.is_set():
                    raise OSError("Sensor stream ended")
            except (OSError, UpstreamHttpError, ValueError):
                self.sensor_snapshot = (monotonic(), "OFFLINE", None)
                if not warned_connection:
                    LOG.warning("초음파 센서에 연결할 수 없습니다. 다시 연결합니다.")
                    warned_connection = True
                self.stop.wait(RETRY_SECONDS)

    def update_sensor(self, reading: SensorReading | None) -> None:
        now = monotonic()
        previous_at, previous_status, _ = self.sensor_snapshot
        cycle = self.cycle
        if reading is not None and reading.trigger_id is not None and reading.trigger_id not in self.finalized_triggers:
            if cycle is None or cycle.trigger_id != reading.trigger_id:
                # 인식 도중 시설을 전환해도 차량 감지가 시작된 시설에 기록한다.
                cycle = RecognitionCycle(reading.trigger_id, self.camera.facility_id)
                self.cycle = cycle
            if (
                reading.phase == "COLLECTING"
                and COLLECTING_MIN_DISTANCE_M <= reading.distance_m <= COLLECTING_MAX_DISTANCE_M
            ):
                if (
                    cycle.collecting_after is None
                    or previous_status != "AVAILABLE"
                    or now - previous_at >= SENSOR_TRIGGER_MAX_AGE_SECONDS
                ):
                    latest = self.latest
                    cycle.collecting_after = latest.sequence if latest is not None else 0
            else:
                cycle.collecting_after = None
            if reading.phase == "FINAL":
                # FINAL 요청은 일시적인 센서 연결 끊김이나 다음 차량이 와도 유지합니다.
                now_at = datetime.now(KST)
                cycle.final_at = min(reading.final_at or now_at, now_at)
                self.finalized_triggers.add(cycle.trigger_id)
                self.final_requests.put(cycle)
        elif cycle is not None:
            cycle.collecting_after = None
        self.sensor_snapshot = (now, "AVAILABLE" if reading else "NO_MEASUREMENT", reading)

    def run_final_capture(self, camera: CameraStream) -> None:
        while not self.stop.is_set():
            try:
                cycle = self.final_requests.get(timeout=JOB_WAIT_SECONDS)
            except Empty:
                continue
            jpeg = None
            for attempt in range(FINAL_FRAME_ATTEMPTS):
                try:
                    jpeg = fetch_final_frame(camera.source, cycle.trigger_id)
                    break
                except (OSError, UpstreamHttpError, ValueError):
                    if attempt == FINAL_FRAME_ATTEMPTS - 1:
                        LOG.warning("마지막 번호판 촬영 영상을 확보하지 못했습니다. 수집된 인식 결과를 사용합니다.")
                    elif self.stop.wait(RETRY_SECONDS):
                        return
            self.final_frames.put((cycle, jpeg))

    def run_automatic(self, camera: CameraStream) -> None:
        while not self.stop.is_set():
            try:
                cycle, jpeg = self.final_frames.get_nowait()
            except Empty:
                self.collect_latest(camera)
                self.stop.wait(0.01)
                continue
            event_key = f"ultrasonic-{camera.camera_id}-{cycle.trigger_id}"
            if jpeg is not None:
                with self.ocr_lock:
                    frame = CameraFrame(jpeg, cycle.final_at or datetime.now(KST), monotonic())
                    self.collect_frame(cycle, frame, event_key)
            result = cycle.select(event_key)
            cycle.seen_frames.clear()
            cycle.votes.clear()
            cycle.fallback = None
            self.storage_jobs.put((cycle, result))

    def collect_latest(self, camera: CameraStream) -> None:
        if not self.ocr_lock.acquire(blocking=False):
            return
        try:
            cycle, frame = self.cycle, self.latest
            updated_at, _, reading = self.sensor_snapshot
            now = monotonic()
            collecting_after = cycle.collecting_after if cycle else None
            if (
                cycle is None
                or collecting_after is None
                or reading is None
                or reading.trigger_id != cycle.trigger_id
                or reading.phase != "COLLECTING"
                or now - updated_at >= SENSOR_TRIGGER_MAX_AGE_SECONDS
                or frame is None
                or frame.sequence <= collecting_after
                or frame.sequence <= cycle.last_checked_sequence
                or now - frame.received_at > FRAME_MAX_AGE_SECONDS
            ):
                return
            cycle.last_checked_sequence = frame.sequence
            self.collect_frame(cycle, frame, f"ultrasonic-{camera.camera_id}-{cycle.trigger_id}")
        finally:
            self.ocr_lock.release()

    def collect_frame(self, cycle: RecognitionCycle, frame: CameraFrame, event_key: str) -> None:
        # 동일 JPEG가 스트림과 마지막 촬영에 모두 나타나도 차량별로 한 표만 집계합니다.
        digest = sha256(frame.jpeg).digest()
        if digest in cycle.seen_frames:
            return
        cycle.seen_frames.add(digest)
        try:
            cycle.record(self.recognize_frame(frame, event_key))
        except HTTPException as error:
            LOG.warning("초음파 번호판 인식 연계 실패. HTTP %d", error.status_code)

    def run_storage(self) -> None:
        while not self.stop.is_set():
            try:
                cycle, result = self.storage_jobs.get(timeout=JOB_WAIT_SECONDS)
            except Empty:
                continue
            if self.store_automatic(cycle.facility_id, result):
                cycle.result = result

    def store_automatic(self, facility_id: int, result: dict[str, Any]) -> bool:
        payload = json.dumps(
            {
                "facilityId": facility_id,
                "cameraCode": self.camera.camera_code,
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
                return True
            except HTTPException as error:
                # 같은 이벤트 키와 결과를 재전송하여 DB 중복 저장 및 OCR 재호출을 막습니다.
                LOG.warning("초음파 인식 이벤트 저장 실패. HTTP %d", error.status_code)
                if error.status_code in {400, 401, 403, 404, 413, 415, 422}:
                    return False
                self.stop.wait(RETRY_SECONDS)
        return False

    def offer(self, jpeg: bytes) -> None:
        # 영상 전송을 기다리게 하지 않고 탐지와 버튼 요청에 같은 최신 프레임을 제공합니다.
        self.latest = CameraFrame(jpeg, datetime.now(KST), monotonic(), next(self.frame_sequence))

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
            cycle = self.cycle
            if cycle is not None and cycle.trigger_id == trigger_id and cycle.result is not None:
                return cycle.result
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

    detection = LivePlateDetection(inference, camera)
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
                Thread(target=detection.run_final_capture, args=(camera,), name="ultrasonic-final-capture"),
                Thread(target=detection.run_automatic, args=(camera,), name="ultrasonic-recognition"),
                Thread(target=detection.run_storage, name="ultrasonic-event-storage"),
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
