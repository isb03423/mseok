# 명석한지성 Edge Device

Raspberry Pi 4에서 카메라 MJPEG 스트리밍과 HC-SR04 초음파 거리 측정을 실행하는 현장 장비 프로젝트입니다.
`edge-device` 개발 브랜치의 루트에서 개발하고, 통합 저장소에서는 `edge-device/` 경로로 관리합니다.

| 파일 | 역할 |
| --- | --- |
| `camera_server.py` | Picamera2 기반 카메라 서버와 MJPEG 영상 송출 |
| `ultrasonic_sensor.py` | GPIO Zero 기반 거리 측정과 중앙값 보정 |
| `requirements.txt` | FastAPI 및 Uvicorn 버전 관리 |

## 설치

Raspberry Pi OS Bookworm 이상과 시스템 Python 3.11 이상을 기준으로 합니다.
Pi의 카메라와 GPIO 라이브러리를 사용하려면 시스템 패키지를 공유하는 가상환경을 만듭니다.

```bash
sudo apt update
sudo apt install -y python3-venv python3-picamera2 python3-gpiozero
/usr/bin/python3 -m venv --system-site-packages .venv
source .venv/bin/activate
python -m pip install -r requirements.txt
python -c "import picamera2, libcamera, gpiozero, fastapi, uvicorn"
```

Pi OS의 `python3-picamera2`와 `libcamera` 버전은 운영체제 패키지를 통해 함께 관리합니다.
실제 설치 버전은 다음 명령으로 확인할 수 있습니다.

```bash
python --version
dpkg-query -W python3-picamera2 python3-gpiozero
python -m pip show fastapi uvicorn
```

## 카메라 서버 실행

```bash
source .venv/bin/activate
python -m uvicorn camera_server:app --host 0.0.0.0 --port 8000 --workers 1
```

- 브라우저 확인 주소 `http://<Pi LAN IP>:8000/`
- MJPEG 송출 주소 `http://<Pi LAN IP>:8000/video`
- AI 백엔드의 `CAMERA_RELAY_SOURCE_URL`에는 위 MJPEG 주소를 설정합니다.
- 카메라 설정은 기존과 동일한 640×480, 목표 62.5fps, 12Mbps입니다. 실제 센서 모드가 이를 지원해야 합니다.
- 카메라를 점유하는 프로세스는 한 대당 하나만 실행합니다. 이 서버는 현장 내부망에서 사용합니다.

## HC-SR04 초음파 거리 센서

Raspberry Pi 4의 40핀 헤더에서 BCM 번호를 사용합니다.
일반 HC-SR04의 ECHO 출력은 5V이므로 GPIO21에 직접 연결하면 안 됩니다. 전원을 끈 상태에서 분압 회로를 구성합니다.

| HC-SR04 | Raspberry Pi 4 |
| --- | --- |
| VCC | 5V (물리 핀 2) |
| GND | GND (물리 핀 39) |
| TRIG | BCM20 (물리 핀 38) |
| ECHO | 분압 회로를 거쳐 BCM21 (물리 핀 40) |

```text
HC-SR04 ECHO ── 330Ω ──┬── GPIO21 (BCM21)
                       │
                      470Ω
                       │
                      GND
```

카메라 서버와 별도의 터미널에서 실행합니다.

```bash
source .venv/bin/activate
python ultrasonic_sensor.py
```

측정 범위는 최대 4m입니다. 원본 거리와 최근 7개 측정값의 중앙값을 cm 단위로 출력하고, 거리 상태와 막대를 표시합니다.
Ctrl+C로 종료하면 점유한 GPIO 핀이 해제됩니다. 거리 측정 값은 현재 터미널에서 확인합니다.

## 코드 검증

```bash
python -m unittest discover -s tests
python -m compileall -q camera_server.py ultrasonic_sensor.py tests
```

테스트는 합성 프레임과 거리값을 사용하므로 실제 카메라와 센서 연결 없이 실행할 수 있습니다.
현장에서는 카메라 `/video` 접속, 거리 변화, 카메라·센서 동시 실행 및 종료 후 리소스 재사용을 확인합니다.

## 참고 문서

- [Raspberry Pi 카메라 설치 가이드](https://www.raspberrypi.com/documentation/accessories/camera-software.html)
- [Raspberry Pi OS Python 가상환경](https://www.raspberrypi.com/documentation/computers/os.html)
- [GPIO Zero 2.0.1 DistanceSensor 및 배선](https://gpiozero.readthedocs.io/en/stable/api_input.html#gpiozero.DistanceSensor)
- [FastAPI 서버 실행](https://fastapi.tiangolo.com/deployment/manually/)
