"""HC-SR04 초음파 센서로 거리 측정하기.

원본 실습 4-8 저작권: 김기태 (Kim Gi Tai)
"""

from collections import deque
from statistics import median
from time import sleep

TRIGGER_PIN = 20
ECHO_PIN = 21
MAX_DISTANCE_M = 4.0
THRESHOLD_DISTANCE_M = 0.3
WINDOW_SIZE = 7
MEASUREMENT_INTERVAL_SECONDS = 0.1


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


def main() -> None:
    from gpiozero import DistanceSensor

    window: deque[float] = deque(maxlen=WINDOW_SIZE)
    print("초음파 거리 측정을 시작합니다.")
    print("센서 앞에 물체를 놓고 거리를 바꿔 보세요.")
    print("Ctrl + C로 종료합니다.")
    print("-" * 64)
    try:
        # 종료하거나 예외가 발생하면 사용하던 GPIO 핀을 해제합니다.
        with DistanceSensor(
            echo=ECHO_PIN,
            trigger=TRIGGER_PIN,
            max_distance=MAX_DISTANCE_M,
            threshold_distance=THRESHOLD_DISTANCE_M,
            queue_len=1,
        ) as sensor:
            while True:
                raw_cm = sensor.distance * 100
                cm = robust_cm(raw_cm, window)
                print(
                    f"\r원본 {raw_cm:6.1f}cm   보정 {cm:6.1f}cm   {distance_state(cm):10s} [{gauge(cm)}]",
                    end="",
                    flush=True,
                )
                sleep(MEASUREMENT_INTERVAL_SECONDS)
    except KeyboardInterrupt:
        print("\n측정을 종료합니다.")


if __name__ == "__main__":
    main()
