# AI 백엔드

## 로컬 실행

Python 3.12.0과 uv를 사용합니다. AI 백엔드 루트에서 실행합니다.
번호판 인식에 필요한 파이썬 코드와 가중치를 `providers/plate_model/`에 두고
동일한 `.venv`에서 CPU로 추론합니다.

```powershell
uv sync --locked --extra plate
# 최초 1회 .env.example을 .env로 복사하고 현장 설정을 입력합니다.
.\scripts\start-local-ai.ps1
```

CMD에서는 `scripts\start-local-ai.cmd`를 실행합니다. 기본 포트는 8090입니다.
FastAPI 한 프로세스가 카메라 영상 수신, YOLO 탐지 영상 생성, CRNN 인식 및 Spring 연동을 처리합니다.
`-AiPort`로 포트를 변경할 수 있습니다.

Windows에서 기본 실행 시 시설 설정 창과 서버가 함께 열립니다. **1521** 또는 **3585** 버튼을 누르면
서버 재시작 없이 시설이 전환됩니다. 이미 시작된 자동 인식은 감지를 시작한 시설에 기록됩니다.
기존 영상 세션은 유지되므로 전환 후 새 시설 화면에서 카메라 목록을 다시 조회하세요.
창을 닫으면 서버도 종료됩니다. 창 없이 실행하려면 `-NoGui`를 사용합니다. `-Reload`도 서버만 실행합니다.

설정 창은 `.env`의 `CAMERA_RELAY_FACILITY_ID`만 변경합니다. 카메라 ID는 기존 값을 사용합니다.
최신 키인 `CAMERA_FACILITY_ID`가 있으면 서버와 동일하게 최신 키를 우선합니다.
같은 키를 시스템 환경변수에 지정하면 파일보다 우선하므로 시설 전환 시 해당 환경변수를 해제하세요.

- [서버 상태](http://127.0.0.1:8090/health)
- [모델 준비 상태](http://127.0.0.1:8090/health/models)
- [Swagger UI](http://127.0.0.1:8090/docs)

직접 실행하려면 다음과 같이 실행합니다.

```powershell
uv run --locked --extra plate --env-file .env uvicorn app.main:app --host 127.0.0.1 --port 8090 --no-access-log
```

모델을 사용하지 않는 환경은 `PLATE_MODELS_ENABLED=0`을 지정하고 기본 의존성만 설치할 수 있습니다.

## 모델 구성

팀의 `번호판_백엔드_전달용` 추론 코드와 네 가중치를 가져왔습니다.

| 가중치 (`providers/plate_model/assets/`) | 용도 |
| --- | --- |
| `plate_yolo11s.pt` | 번호판 위치 검출 |
| `row_detector_100ep.pt` | 1줄, 2줄 및 세로 지역명 글자 줄 검출 |
| `character_yolo11s.pt` | 글자 줄 검출 실패 시 글자 위치로 보조 처리 |
| `crnn_ctc_best84.pt` | CRNN-CTC 문자열 인식 |

번호판 검출 → 줄 검출 또는 글자 위치 보조 검출 → CRNN 인식 → 중복 박스 및 스티커 후보 후처리 순으로 처리합니다.
기본 번호판 검출 임계값은 0.20이고, 기존 연계 계약대로 검출·OCR 신뢰도의 최솟값이 0.8 이상인
Spring의 차량번호 형식에도 맞는 후보를 `SUCCESS`로 분류합니다. 유효 형식이 없거나 신뢰도가 낮으면 `LOW_CONFIDENCE`,
검출 후보가 없으면 `FAIL`입니다. 원래 검출 후보와 두 신뢰도, 원본 이미지 기준 좌표,
모델 버전 및 처리 시간도 이미지 인식 API 응답에 포함합니다.

전달 코드의 전처리 및 인식 알고리즘을 유지하고 API 응답 형식으로 변환합니다.
모델 경로와 버전은 `.env`의 `PLATE_*_MODEL_PATH`, `PLATE_MODEL_VERSION`으로 지정합니다.
경로는 AI 백엔드 루트 기준 상대 경로 또는 절대 경로를 사용할 수 있습니다.
가중치를 교체하면 대응하는 `PLATE_*_MODEL_SHA256`과 모델 버전을 갱신하고 서버를 재시작합니다.
SHA-256은 `Get-FileHash -Algorithm SHA256 <파일경로>`로 확인할 수 있습니다.
환경변수를 생략하면 기본 가중치와 `providers/plate_model/SHA256.txt`의 체크섬을 사용합니다.
모델 누락·변조·초기화 실패는 FastAPI 시작 실패로 처리합니다.
가중치는 Git 추적에서 제외하므로 다른 PC에서는 위 네 파일을 해당 `assets/` 경로에 배치해야 합니다.

사용 환경은 Python 3.12.0, PyTorch 2.8.0 CPU, torchvision 0.23.0 CPU, Ultralytics 8.4.215이며
나머지 의존성도 `uv.lock`으로 고정합니다. 추론 서버 실행 중 모델 학습이나 가중치 다운로드는 수행하지 않습니다.

## 코드 검증

```sh
uv run --locked --extra plate pyright
uv run --locked --extra plate ruff format --check .
uv run --locked --extra plate ruff check .
uv run --locked --extra plate python -m pytest
```

### 합성 이미지 CPU 검증 기록 (2026-12-22)

AMD Ryzen 9 8940HX Windows 환경에서 640×480 합성 차량 이미지 5장과 빈 이미지 1장을
같은 JPEG 인코딩으로 비교했습니다. 기존 모델과 신규 모델은 각각 해당 추론 프로세스의 기본 설정을 사용했습니다.

| 지표 | 기존 YOLO / CRNN | 전달 모델 |
| --- | ---: | ---: |
| 번호판 위치 검출 | 3/5 | 4/5 |
| OCR 후보 검출 | 3/5 | 4/5 |
| 전체 문자열 완전 일치 (미검출 포함) | 0/5 | 4/5 |
| 성공 상태의 완전 일치 | 0/5 | 1/5 |
| 평균 이미지 인식 API 응답 | 89.6 ms | 137.9 ms |

빈 이미지에서 두 모델 모두 `FAIL`을 반환했습니다. 신규 모델은 나머지 세 건을 신뢰도 기준에 따라
`LOW_CONFIDENCE`로 반환했습니다. 번호판 인식 정확도 검증에는 실제 환경의 비식별 고정 검증셋이 추가로 필요합니다.

```powershell
# 로컬 서비스 실행 후 합성 이미지만 전송합니다.
uv run --no-sync --env-file .env python scripts/check_synthetic_plates.py
```

## 현장 연계

Java 백엔드와 같은 `FIELD_SERVICE_KEY`를 환경변수로 주입합니다. 내부 API는 `X-Service-Key`로 인증합니다.

### 카메라 직접 수신 및 YOLO 탐지 영상

Raspberry Pi의 기존 `/video` MJPEG 스트림을 FastAPI가 한 번 연결해 직접 수신합니다.
수신 스레드는 최신 JPEG만 교체하고 별도의 탐지 스레드가 처리 가능한 최신 프레임을 YOLO에 전달합니다.
탐지가 끝난 프레임에 OpenCV로 번호판 박스와 신뢰도를 그려 MJPEG로 재생하며,
번호판이 없는 프레임도 그대로 갱신합니다. 재생 FPS는 AI 처리 속도와 카메라 FPS에 따라 달라집니다.
여러 브라우저는 같은 처리 결과를 재생하므로 카메라 연결이나 추론을 반복하지 않습니다.

```powershell
$env:FIELD_SERVICE_KEY = '<Java 백엔드와 공유하는 로컬 테스트 키>'
$env:CAMERA_SOURCE_URL = 'http://<Pi LAN IP>:8000/video'
$env:CAMERA_FACILITY_ID = '1'
$env:CAMERA_ID = '1'
$env:CAMERA_PLAYBACK_BASE_URL = 'https://localhost'
.\scripts\start-local-ai.ps1
```

`GET /internal/cameras?facilityId=1`의 상태가 `ONLINE`이면 같은 서비스 키로
`POST /internal/cameras/1/live-sessions`에 `{"viewerId":1,"protocol":"MJPEG"}`를 보냅니다.
`data.playbackUrl`은 10분 동안 사용할 수 있는 AI 처리 영상 주소입니다.
`annotated=true`는 이미지에 박스가 이미 그려졌음을 나타냅니다. `overlayUrl`은 센서 상태와 OCR 준비 여부를 제공합니다.
브라우저에서는 Vue의 동일 출처 재생 프록시를 사용하고 Spring의 `FIELD_SERVICE_BASE_URL`을 AI 주소로 지정합니다.
Uvicorn 액세스 로그는 재생 URL 토큰이 기록되지 않도록 끕니다.

### 이벤트 기반 CRNN 인식

**번호판 인식** 버튼을 누르면 Spring이 카메라 권한을 확인한 뒤
`POST /internal/cameras/{cameraId}/plate-recognitions`를 호출합니다. AI는 요청 시점의 최신 원본 프레임 한 장으로
YOLO와 CRNN을 실행하며, Spring은 인식 기록 및 방역 결과를 등록합니다.
탐지 영상과 OCR은 동일한 모델을 공유합니다. OCR이 진행되는 동안에는 영상용 YOLO 프레임을 건너뜁니다.
인식 결과의 감지 시각, 이벤트 키와 상태·신뢰도 응답 형식은 기존 계약을 사용합니다.

`BACKEND_BASE_URL`을 설정하면 브라우저와 무관하게 카메라 주소와 같은 위치의 `/distance/stream` SSE에 연결합니다.
측정값이 없거나 연결이 끊어지면 상태를 갱신하고, 연결 장애 시 자동으로 재연결합니다.
새 `recognitionTriggerId`가 들어오면 차량별 집계를 시작합니다.

- `COLLECTING` (10~20cm 포함) 동안 OCR이 끝날 때마다 최신 원본 프레임을 인식합니다.
  처리 중 도착한 중간 프레임은 건너뛰고 동일 JPEG는 감지 ID마다 한 번만 집계합니다.
- `PAUSED` 또는 측정값 없음 상태에서는 추가 OCR을 중단하고 해당 감지 ID의 집계를 유지합니다.
- `FINAL`을 받으면 Pi의 `GET /recognition/{triggerId}/final-frame`에서 마지막 JPEG를 확보합니다.
  마지막 촬영도 중복 JPEG가 아니면 OCR에 포함됩니다. 촬영 요청 시각인 `recognitionFinalAt`은 최종 이벤트 시각으로 사용합니다.
- 유효한 번호판의 인식 횟수가 가장 많은 결과를 선택합니다. 동률이면 OCR 신뢰도, 다음으로 탐지 신뢰도가 높은 결과를 사용합니다.
  마지막 촬영 확보에 실패하면 기존 집계를 사용하며, 인식 결과도 없으면 `FAIL`을 반환합니다.

최종 결과만 Spring의 `POST /internal/plate-events`로 저장합니다.
공유 서비스 키와 `ultrasonic-{cameraId}-{triggerId}` 이벤트 키를 사용하고 일시적인 저장 실패 시 같은 결과의 재전송을 시도합니다.
촬영 확보 또는 Spring 저장 중에도 최신 차량의 수집 상태를 처리합니다.
Vue는 서명된 재생 세션의 `detections.sse` 연결로 거리, `recognitionTriggerId`, `recognitionReady`를 받고,
기존 Spring SSE 갱신 신호로 저장된 자동 인식 결과를 반영합니다.

| 환경변수 | 용도 |
| --- | --- |
| `FIELD_SERVICE_KEY` | Spring과 AI의 공유 서비스 키 |
| `PLATE_MODELS_ENABLED` | 모델 로드 여부 (`1`: 활성, `0`: 비활성) |
| `PLATE_MODEL_VERSION` | 인식 API에 반환할 모델 버전 |
| `PLATE_DETECTION_MODEL_PATH` | 번호판 검출 가중치 경로 |
| `PLATE_ROW_MODEL_PATH` | 글자 줄 검출 가중치 경로 |
| `PLATE_CHARACTER_MODEL_PATH` | 개별 글자 검출 가중치 경로 |
| `PLATE_OCR_MODEL_PATH` | OCR 가중치 경로 |
| `PLATE_*_MODEL_SHA256` | 각 가중치의 SHA-256 체크섬 |
| `PLATE_CPU_THREADS` | CPU 추론 스레드 수 (기본 4) |
| `PLATE_DETECTION_THRESHOLD` | 번호판 탐지 후보 기준 (기본 0.20) |
| `PLATE_DETECTION_SUCCESS_THRESHOLD` | 인식 성공에 필요한 탐지 신뢰도 (기본 0.5) |
| `PLATE_OCR_THRESHOLD` | 인식 성공에 필요한 OCR 신뢰도 (기본 0.8, 기존 `PLATE_RECOGNITION_THRESHOLD` 값 호환) |
| `CAMERA_SOURCE_URL` | Pi의 MJPEG 원본 영상 주소 |
| `CAMERA_FACILITY_ID`, `CAMERA_ID`, `CAMERA_CODE` | 시설 및 카메라 식별값 |
| `CAMERA_PLAYBACK_BASE_URL` | 브라우저에서 접근할 재생 주소의 기본 URL |
| `BACKEND_BASE_URL` | 초음파 자동 인식 결과를 저장할 Spring Boot 주소 |
| `EQUIPMENT_PREDICTION_BASE_URL` | 설비 예측 서비스 주소 |

기존 `.env`의 `CAMERA_RELAY_*` 카메라 설정도 읽을 수 있습니다. 별도 OCR·YOLO 공급자 주소와 키는 제거해도 됩니다.
Spring에는 대상 시설에 적용되는 판정 정책이 필요합니다. 검증 시에는 별도 로컬 DB 스키마와 합성 번호판을 사용합니다.
