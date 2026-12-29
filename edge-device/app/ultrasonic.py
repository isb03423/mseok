import asyncio
import json
from collections import deque
from collections.abc import AsyncIterator, Callable, Iterator
from contextlib import contextmanager
from datetime import datetime, timedelta, timezone
from pathlib import Path
from statistics import median
from threading import Lock
from time import monotonic
from typing import Literal
from uuid import uuid4

from fastapi import APIRouter, HTTPException, Request, Response
from fastapi.responses import FileResponse, StreamingResponse
from typing_extensions import TypedDict

TRIGGER_PIN = 20
ECHO_PIN = 21
MAX_DISTANCE_M = 4.0
THRESHOLD_DISTANCE_M = 0.3
WINDOW_SIZE = 7
READING_TIMEOUT_SECONDS = 1.0
STREAM_INTERVAL_SECONDS = 0.15
RECOGNITION_MIN_CM = 10
RECOGNITION_MAX_CM = 20
RECOGNITION_RESET_CM = 22
KST = timezone(timedelta(hours=9))
router = APIRouter()


def robust_cm(raw_cm: float, window: deque[float]) -> float:
    window.append(raw_cm)
    if len(window) < 3:
        return raw_cm
    # 중앙값을 사용해 일시적으로 튀는 측정값의 영향을 줄입니다.
    return median(window)


def distance_state(cm: float) -> str:
    if cm < 10:
        return "매우 가까움"
    if cm < 30:
        return "가까움"
    if cm < 100:
        return "보통"
    return "멀음"


class UltrasonicSample(TypedDict):
    rawDistanceM: float
    distanceM: float
    state: str
    measuredAt: str
    recognitionTriggerId: str | None
    recognitionPhase: Literal["COLLECTING", "PAUSED", "FINAL"] | None
    recognitionFinalAt: str | None


class UltrasonicReadings:
    def __init__(self, request_final_frame: Callable[[str], None] | None = None) -> None:
        self._lock = Lock()
        self._window: deque[float] = deque(maxlen=WINDOW_SIZE)
        self._latest: UltrasonicSample | None = None
        self._updated_at = 0.0
        self._trigger_id: str | None = None
        self._final_at: str | None = None
        self._request_final_frame = request_final_frame

    def record(self, raw_m: float | None) -> None:
        with self._lock:
            now = monotonic()
            # 짧은 반사파 손실에는 감지 상태를 유지하고 1초 이상 없으면 다시 감지할 수 있게 합니다.
            if now - self._updated_at > READING_TIMEOUT_SECONDS:
                self._trigger_id = None
                self._final_at = None
                self._window.clear()
            if raw_m is None:
                self._window.clear()
                self._latest = None
                return

            cm = robust_cm(raw_m * 100, self._window)
            measured_at = datetime.now(KST).isoformat()
            if cm > RECOGNITION_RESET_CM:
                self._trigger_id = None
                self._final_at = None
            elif self._trigger_id is None and cm <= RECOGNITION_MAX_CM:
                self._trigger_id = uuid4().hex

            phase = None
            if self._trigger_id is not None:
                if cm < RECOGNITION_MIN_CM and self._final_at is None:
                    self._final_at = measured_at
                    if self._request_final_frame is not None:
                        self._request_final_frame(self._trigger_id)
                if self._final_at is not None:
                    phase = "FINAL"
                else:
                    phase = "COLLECTING" if cm <= RECOGNITION_MAX_CM else "PAUSED"
            self._latest = {
                "rawDistanceM": round(raw_m, 4),
                "distanceM": round(cm / 100, 4),
                "state": distance_state(cm),
                "measuredAt": measured_at,
                "recognitionTriggerId": self._trigger_id,
                "recognitionPhase": phase,
                "recognitionFinalAt": self._final_at,
            }
            self._updated_at = now

    def latest(self) -> UltrasonicSample | None:
        with self._lock:
            if monotonic() - self._updated_at > READING_TIMEOUT_SECONDS:
                return None
            return self._latest


@contextmanager
def ultrasonic_readings(request_final_frame: Callable[[str], None] | None = None) -> Iterator[UltrasonicReadings]:
    # Raspberry Pi OS 시스템 패키지에서 제공하는 GPIO Zero를 사용합니다.
    from gpiozero import DistanceSensor  # pyright: ignore[reportMissingImports]
    from gpiozero.pins.lgpio import LGPIOFactory  # pyright: ignore[reportMissingImports]

    readings = UltrasonicReadings(request_final_frame)

    class ReportingDistanceSensor(DistanceSensor):
        def _read(self) -> float | None:
            # GPIO Zero의 측정 스레드에서 새 반사파와 무응답을 구분합니다.
            # distance 속성만 사용하면 무응답 시 마지막 측정값이 남을 수 있습니다.
            normalized = super()._read()
            readings.record(None if normalized is None else normalized * MAX_DISTANCE_M)
            return normalized

    # 최신 Pi 5 커널에서 40핀 헤더는 RP1의 gpiochip0에 연결됩니다.
    with (
        LGPIOFactory(chip=0) as factory,
        ReportingDistanceSensor(
            echo=ECHO_PIN,
            trigger=TRIGGER_PIN,
            max_distance=MAX_DISTANCE_M,
            threshold_distance=THRESHOLD_DISTANCE_M,
            queue_len=1,
            partial=True,
            pin_factory=factory,
        ),
    ):
        yield readings


@router.get("/distance")
def distance(request: Request, response: Response) -> UltrasonicSample:
    readings: UltrasonicReadings = request.app.state.ultrasonic
    sample = readings.latest()
    if sample is None:
        raise HTTPException(status_code=503, detail="초음파 거리 측정값을 사용할 수 없습니다.")
    response.headers["Cache-Control"] = "no-store"
    return sample


@router.get("/distance/stream", response_class=StreamingResponse)
def distance_stream(request: Request) -> Response:
    headers = {"Cache-Control": "no-store", "Vary": "Accept"}
    accept = request.headers.get("accept", "")
    # 브라우저에서 직접 열면 모니터를 제공하고 EventSource와 AI는 SSE를 수신합니다.
    if "text/html" in accept and "text/event-stream" not in accept:
        return FileResponse(Path(__file__).with_name("distance_stream.html"), media_type="text/html", headers=headers)

    readings: UltrasonicReadings = request.app.state.ultrasonic

    async def events() -> AsyncIterator[str]:
        while True:
            # 수신 측은 최신 측정값과 무응답 상태를 같은 연결에서 받습니다.
            yield f"data: {json.dumps(readings.latest(), ensure_ascii=False)}\n\n"
            await asyncio.sleep(STREAM_INTERVAL_SECONDS)

    return StreamingResponse(
        events(),
        media_type="text/event-stream",
        headers={**headers, "X-Accel-Buffering": "no"},
    )
