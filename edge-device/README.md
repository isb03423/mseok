# 명석한지성 Edge Device

Raspberry Pi 5에서 USB 웹캠 MJPEG 스트리밍과 HC-SR04 초음파 거리 측정을 실행하는 현장 장비 프로젝트입니다.
`edge-device` 개발 브랜치의 루트에서 개발하고, 통합 저장소에서는 `edge-device/` 경로로 관리합니다.

| 파일 | 역할 |
| --- | --- |
| `app/main.py` | FastAPI 진입점, 장비 시작·종료와 라우터 연결 |
| `app/camera.py` | OpenCV(V4L2) 웹캠 설정, 최신 프레임, MJPEG 영상 송출 및 마지막 촬영 |
| `app/ultrasonic.py` | 초음파 거리 측정, 중앙값 보정, 자동 인식 구간 및 거리 조회 |
| `app/distance_stream.html` | 초음파 실시간 거리와 인식 상태를 표시하는 브라우저 화면 |
| `scripts/ultrasonic_monitor.py` | 서버 실행 전 HC-SR04 단독 점검 |
| `tests/` | 합성 장비를 이용한 API 및 기능 검증 |
| `pyproject.toml`, `uv.lock` | Python 의존성 및 검증 도구 관리 |

## 설치

최신 커널의 Raspberry Pi OS Bookworm 이상과 시스템 Python 3.11 이상을 기준으로 합니다(Trixie의 기본 Python은 3.13).
OpenCV와 GPIO Zero(lgpio)는 Raspberry Pi OS 패키지를 통해 설치하고, FastAPI와 Uvicorn은 uv로 관리합니다.
OS 패키지를 사용할 수 있도록 시스템 Python으로 가상환경을 구성합니다.

uv가 설치되어 있지 않으면 [공식 설치 안내](https://docs.astral.sh/uv/getting-started/installation/)에 따라 먼저 설치합니다.

```bash
sudo apt update
sudo apt install -y python3-venv python3-opencv python3-gpiozero python3-lgpio v4l-utils gpiod
/usr/bin/python3 -c "import cv2, gpiozero, lgpio"
uv venv --python /usr/bin/python3 --system-site-packages
uv sync --locked --no-dev --python /usr/bin/python3
uv run --locked --no-dev python -c "import cv2, gpiozero, lgpio, fastapi, uvicorn"
```

이미 시스템 Python으로 만든 `--system-site-packages` 가상환경이 있다면 `uv sync` 단계부터 진행합니다.
OpenCV와 lgpio 버전은 운영체제 패키지를 통해 관리합니다.
실제 설치 버전은 다음 명령으로 확인할 수 있습니다.

```bash
uv run --locked --no-dev python --version
dpkg-query -W python3-opencv python3-gpiozero python3-lgpio
uv pip show fastapi uvicorn
```

### 웹캠 및 GPIO 장치 확인

USB 웹캠을 연결한 후 카메라 장치와 지원 해상도·FPS를 확인합니다.

```bash
v4l2-ctl --list-devices
v4l2-ctl --device /dev/video0 --list-formats-ext
gpiodetect
```

기본 웹캠 장치는 `/dev/video0`입니다. 다른 번호로 인식되면 `CAMERA_DEVICE`에 해당 장치를 지정합니다.
`gpiodetect` 출력에는 `gpiochip0 [pinctrl-rp1]`이 표시되어야 합니다.
이전 커널에서 `gpiochip4`로 표시될 경우 Raspberry Pi OS를 업데이트합니다.

### 시스템 패키지 import 오류 해결

시스템 Python에서 먼저 OpenCV와 GPIO 라이브러리를 불러올 수 있는지 확인합니다.

```bash
/usr/bin/python3 -c "import cv2, gpiozero, lgpio"
grep -E '^(home|include-system-site-packages)' .venv/pyvenv.cfg
```

첫 번째 명령이 실패하면 위 OS 패키지 설치 명령을 실행합니다.
시스템 Python에서 성공하고 가상환경에서 실패하면 시스템 패키지를 공유하도록 가상환경을 다시 구성합니다.
기존 가상환경을 활성화한 터미널에서는 먼저 `deactivate`를 실행합니다.

```bash
mv .venv ".venv.backup.$(date +%Y%m%d-%H%M%S)"
uv venv --python /usr/bin/python3 --system-site-packages
uv sync --locked --no-dev --python /usr/bin/python3
.venv/bin/python -c "import cv2, gpiozero, lgpio, fastapi, uvicorn"
```

백업 가상환경은 새 환경에서 정상 실행을 확인할 때까지 보관합니다.

## 통합 서버 실행

카메라와 초음파 센서를 모두 연결한 뒤 한 번만 실행합니다.

```bash
uv run --locked --no-dev uvicorn app.main:app --host 0.0.0.0 --port 8000 --workers 1 --timeout-graceful-shutdown 5
```

웹캠이 `/dev/video2`로 인식된 경우에는 다음과 같이 실행합니다. `/dev/v4l/by-id/` 아래의 웹캠 링크도 지정할 수 있습니다.

```bash
CAMERA_DEVICE=/dev/video2 uv run --locked --no-dev uvicorn app.main:app --host 0.0.0.0 --port 8000 --workers 1 --timeout-graceful-shutdown 5
```

이전에 사용한 `camera_server:app` 진입점도 동일한 서버를 실행합니다.

- 브라우저 확인 주소 `http://<Pi LAN IP>:8000/`
- MJPEG 송출 주소 `http://<Pi LAN IP>:8000/video`
- 초음파 거리 조회 주소 `http://<Pi LAN IP>:8000/distance`
- 초음파 SSE 연결 주소 `http://<Pi LAN IP>:8000/distance/stream`
- 마지막 인식 JPEG 주소 `http://<Pi LAN IP>:8000/recognition/{trigger_id}/final-frame`
- AI 백엔드의 `CAMERA_RELAY_SOURCE_URL`에는 위 MJPEG 주소를 설정합니다.
- 웹캠에 1280×720, MJPG, 목표 30fps를 요청합니다. 기기와 협상한 해상도와 FPS는 시작 로그에서 확인할 수 있습니다.
- 서버 시작 시 웹캠에 자동 초점 해제와 수동 초점값 40을 요청합니다. 실제 적용 상태는 시작 로그에서 확인합니다.
- 웹캠의 MJPG 프레임이 독립 JPEG 형식이면 원본을 직접 송출합니다. 지원하지 않는 경우에는 기존 JPEG 인코딩으로 전환합니다.
- 실제 송출 FPS는 웹캠의 조명·노출 설정과 JPEG 인코딩 성능에 따라 달라집니다.
- 카메라를 점유하는 프로세스는 한 대당 하나만 실행합니다. 이 서버는 현장 내부망에서 사용합니다.
- 웹캠 분리 등으로 영상 읽기에 실패하면 영상 송출을 종료합니다. 연결을 확인하고 서버를 재실행합니다.

`GET /distance` 응답 예시 (거리 단위 m)

```json
{
    "rawDistanceM": 0.25,
    "distanceM": 0.26,
    "state": "가까움",
    "measuredAt": "2026-12-21T18:00:00+09:00",
    "recognitionTriggerId": null,
    "recognitionPhase": null,
    "recognitionFinalAt": null
}
```

반사파를 받지 못하거나 최신 측정값이 없으면 HTTP 503을 반환합니다.

`GET /distance/stream`은 요청의 `Accept` 헤더에 따라 응답합니다.

- `text/html`을 포함하고 `text/event-stream`을 제외한 요청에는 브라우저 화면을 제공합니다. 화면에는 보정 거리(cm)와 감지 상태를 최신순으로 최대 5건 표시합니다.
- 그 외의 요청에는 150ms마다 최신 측정값을 SSE로 전송합니다. AI 백엔드에서는 `Accept: text/event-stream`으로 연결하고, 연결이 끊어지면 재연결합니다. 각 이벤트의 `data`에는 `/distance`와 같은 형식의 JSON이 들어가며, 측정값이 없으면 `data: null`을 전송합니다.

서버를 종료하면 센서 GPIO와 카메라를 해제합니다.

중앙값으로 보정한 거리가 20cm 이하에 도달하면 번호판 인식용 `recognitionTriggerId`를 생성합니다.
첫 감지부터 10cm 미만이면 곧바로 `FINAL`로 전환합니다.

| `recognitionPhase` | 의미 |
| --- | --- |
| `null` | 감지 대기. 감지 ID가 없는 상태에서 20cm를 초과하면 계속 대기 |
| `COLLECTING` | 10~20cm(포함)에서 최신 프레임으로 반복 OCR 수행 |
| `PAUSED` | 감지 중 20cm 초과 22cm 이하로 멀어지면 ID를 유지하고 추가 OCR 대기 |
| `FINAL` | 처음 10cm 미만으로 측정되어 마지막 촬영을 요청한 상태. 감지가 끝날 때까지 유지 |

보정 거리가 22cm를 초과하거나 마지막 유효 측정 후 1초가 지나면 감지를 초기화합니다.
그 전에 반사파가 돌아오면 기존 감지 ID를 유지합니다.

### 마지막 인식 프레임 조회

`FINAL`로 전환할 때 `recognitionFinalAt`에 거리 측정 시각을 기록하고 같은 ID로 한 번만 촬영을 요청합니다.
카메라는 요청 후 1초 안에 도착한 첫 JPEG를 메모리에 저장합니다.

`GET /recognition/{trigger_id}/final-frame`의 `{trigger_id}`에 거리 응답의 `recognitionTriggerId` 값을 넣습니다.
촬영이 진행 중이면 촬영 요청 시점부터 1초가 되는 시각까지 기다립니다.
해당 ID의 JPEG가 있으면 HTTP 200(`image/jpeg`), 없으면 HTTP 404를 반환합니다.
저장된 JPEG는 감지가 끝난 뒤에도 조회할 수 있으며 다음 감지의 마지막 JPEG를 확보하면 교체합니다.

AI 백엔드에서는 같은 감지 ID의 `COLLECTING` 구간에서 중복 프레임을 제외하고 가능한 횟수만큼 OCR을 수행하도록 연동해야 합니다.
`FINAL` 상태를 받으면 마지막 JPEG도 인식하고, 가장 많이 인식된 번호를 선택해 Spring으로 전달합니다.
Vue는 기존 Spring SSE 이벤트를 통해 최종 결과를 화면에 반영합니다.

## HC-SR04 초음파 거리 센서

Raspberry Pi 5의 40핀 헤더에서 BCM 번호를 사용하며 GPIO Zero의 lgpio 핀 팩토리(`gpiochip0`)로 제어합니다.
일반 HC-SR04의 ECHO 출력은 5V이므로 GPIO21에 직접 연결하면 안 됩니다. 전원을 끈 상태에서 분압 회로를 구성합니다.

| HC-SR04 | Raspberry Pi 5 |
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

센서만 점검할 때는 통합 서버를 종료한 상태에서 실행합니다.

```bash
uv run --locked --no-dev python -m scripts.ultrasonic_monitor
```

기존 `python ultrasonic_sensor.py` 실행 명령도 동일한 점검 스크립트를 실행합니다.

측정 범위는 최대 4m입니다. 최근 7개 측정값의 중앙값으로 보정합니다.
독립 점검 모드에서는 원본과 보정값을 cm 단위로 출력하고, 거리 상태와 막대를 표시합니다.
GPIO Zero 2.0.1의 실제 측정 경로를 사용해 무응답을 검출합니다. Ctrl+C로 종료하면 GPIO 핀이 해제됩니다.

## 코드 검증

```bash
uv sync --locked
uv run --locked pyright
uv run --locked ruff format --check .
uv run --locked ruff check .
uv run --locked python -m pytest
```

테스트는 합성 프레임과 거리값을 사용하므로 실제 카메라와 센서 연결 없이 실행할 수 있습니다.
현장에서는 카메라 `/video` 접속, 거리 변화, 카메라·센서 동시 실행 및 종료 후 리소스 재사용을 확인합니다.

## 참고 문서

- [OpenCV VideoCapture](https://docs.opencv.org/4.10.0/d8/dfe/classcv_1_1VideoCapture.html)
- [OpenCV V4L2 카메라 속성](https://docs.opencv.org/4.10.0/d4/d15/group__videoio__flags__base.html)
- [Raspberry Pi 40핀 GPIO](https://www.raspberrypi.com/documentation/computers/raspberry-pi.html#gpio)
- [GPIO Zero lgpio 핀 팩토리](https://gpiozero.readthedocs.io/en/stable/api_pins.html#lgpio)
- [Raspberry Pi OS Python 가상환경](https://www.raspberrypi.com/documentation/computers/os.html)
- [GPIO Zero 2.0.1 DistanceSensor 및 배선](https://gpiozero.readthedocs.io/en/stable/api_input.html#gpiozero.DistanceSensor)
- [FastAPI 서버 실행](https://fastapi.tiangolo.com/deployment/manually/)
- [uv 프로젝트 구조와 잠금 파일](https://docs.astral.sh/uv/concepts/projects/layout/)
- [uv 가상환경의 시스템 패키지 접근](https://docs.astral.sh/uv/reference/cli/#uv-venv--system-site-packages)
