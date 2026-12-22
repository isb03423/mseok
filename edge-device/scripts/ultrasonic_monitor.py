"""서버를 실행하지 않고 초음파 센서의 측정값을 확인합니다."""

from time import sleep

from app.ultrasonic import ultrasonic_readings

MEASUREMENT_INTERVAL_SECONDS = 0.1


def gauge(cm: float, max_cm: float = 100) -> str:
    length = int(min(cm, max_cm) / max_cm * 30)
    return "#" * length + "." * (30 - length)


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
                    raw_cm = sample["rawDistanceM"] * 100
                    cm = sample["distanceM"] * 100
                    message = f"원본 {raw_cm:6.1f}cm   보정 {cm:6.1f}cm   {sample['state']:10s} [{gauge(cm)}]"
                print(f"\r{message:80s}", end="", flush=True)
                sleep(MEASUREMENT_INTERVAL_SECONDS)
    except KeyboardInterrupt:
        print("\n측정을 종료합니다.")


if __name__ == "__main__":
    main()
