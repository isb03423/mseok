"""HC-SR04 초음파 센서로 거리 측정하기.

원본 실습 4-8 저작권: 김기태 (Kim Gi Tai)
"""

from collections import deque
from collections.abc import Iterator
from contextlib import contextmanager
from datetime import datetime, timedelta, timezone
from statistics import median
from threading import Lock
from time import monotonic, sleep

TRIGGER_PIN = 20
ECHO_PIN = 21
MAX_DISTANCE_M = 4.0
THRESHOLD_DISTANCE_M = 0.3
WINDOW_SIZE = 7
MEASUREMENT_INTERVAL_SECONDS = 0.1
READING_TIMEOUT_SECONDS = 1.0
KST = timezone(timedelta(hours=9))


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


def gauge(cm: float, max_cm: float = 100) -> str:
    length = int(min(cm, max_cm) / max_cm * 30)
    return "#" * length + "." * (30 - length)


class UltrasonicReadings:
    def __init__(self) -> None:
        self._lock = Lock()
        self._window: deque[float] = deque(maxlen=WINDOW_SIZE)
        self._latest: dict[str, float | str] | None = None
        self._updated_at = 0.0

    def record(self, raw_m: float | None) -> None:
        with self._lock:
            if raw_m is None:
                self._window.clear()
                self._latest = None
                return

            cm = robust_cm(raw_m * 100, self._window)
            self._latest = {
                "rawDistanceM": round(raw_m, 4),
                "distanceM": round(cm / 100, 4),
                "state": distance_state(cm),
                "measuredAt": datetime.now(KST).isoformat(),
            }
            self._updated_at = monotonic()

    def latest(self) -> dict[str, float | str] | None:
        with self._lock:
            if monotonic() - self._updated_at > READING_TIMEOUT_SECONDS:
                return None
            return self._latest


@contextmanager
def ultrasonic_readings() -> Iterator[UltrasonicReadings]:
    from gpiozero import DistanceSensor

    readings = UltrasonicReadings()

    class ReportingDistanceSensor(DistanceSensor):
        def _read(self) -> float | None:
            # GPIO Zero의 측정 스레드에서 새 반사파와 무응답을 구분합니다.
            # distance 속성만 사용하면 무응답 시 마지막 측정값이 남을 수 있습니다.
            normalized = super()._read()
            readings.record(None if normalized is None else normalized * MAX_DISTANCE_M)
            return normalized

    with ReportingDistanceSensor(
        echo=ECHO_PIN,
        trigger=TRIGGER_PIN,
        max_distance=MAX_DISTANCE_M,
        threshold_distance=THRESHOLD_DISTANCE_M,
        queue_len=1,
        partial=True,
    ):
        yield readings


def main() -> None:
    print("초음파 거리 측정을 시작합니다.")
    print("센서 앞에 물체를 놓고 거리를 바꿔 보세요.")
    print("Ctrl + C로 종료합니다.")
    print("-" * 64)
    try:
        with ultrasonic_readings() as readings:
            while True:
                sample = readings.latest()
                if sample is None:
                    message = "거리 측정값 없음"
                else:
                    raw_cm = float(sample["rawDistanceM"]) * 100
                    cm = float(sample["distanceM"]) * 100
                    message = f"원본 {raw_cm:6.1f}cm   보정 {cm:6.1f}cm   {sample['state']:10s} [{gauge(cm)}]"
                print(f"\r{message:80s}", end="", flush=True)
                sleep(MEASUREMENT_INTERVAL_SECONDS)
    except KeyboardInterrupt:
        print("\n측정을 종료합니다.")


if __name__ == "__main__":
    main()
