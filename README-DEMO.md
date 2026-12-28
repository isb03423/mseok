# BIONEX 로컬 Docker 시연

시연 주소는 [https://localhost](https://localhost)입니다. 443 포트에서 HTTPS와 HTTP/2를 사용합니다.
PostgreSQL, Spring Boot, Vue/Caddy, AI 백엔드의 독립 Compose 프로젝트 이름은 `bionex-demo`입니다.
DB 이름은 `mseok_demo`이며 DB 데이터는 `bionex-demo_postgres_data` 볼륨에 저장됩니다.
현재 PC에서 DB 도구로 접속할 때는 `localhost:5433`을 사용합니다. 사용자와 비밀번호는
`.env.demo`의 `DB_USERNAME`, `DB_PASSWORD`에서 확인할 수 있습니다.

## 실행

현재 PC에서는 Docker Desktop과 로컬 HTTPS 인증서(`frontend/.certs.local/localhost.pem`,
`localhost-key.pem`)가 준비되어 있습니다. 로컬 443 포트를 사용하는 Vite를 먼저 중지한 상태에서
통합 저장소 루트에서 실행합니다.

```powershell
.\Start-Demo.ps1 -GpsLog 'C:\Users\User\Downloads\gps_log.csv'
```

첫 실행 시 `.env.demo`의 시연 환경변수를 생성합니다. 현재 독립 개발 폴더의 최신 소스를 빌드하며,
통합 저장소와 독립 폴더가 함께 있으면 `BIONEX_SOURCE_ROOT=..`를 사용합니다.
기존 시연 데이터가 있으면 중복 적재하지 않고, 첨부 GPS 차량의 운행 날짜가 다른 경우 오늘로 이동합니다.
공공시설은 기존 개발 DB에서 조회한 농림축산식품부 데이터를 사용합니다. 최초 적재 시 `.demo-data/mafra-facilities.csv`를
읽으며, 파일이 없으면 로컬 개발 DB에서 공개 시설 목록을 추출합니다. 기존 시연 시설을 실제 공공시설에 연결하고
해당 시설의 진입로를 경유하도록 GPS 경로를 생성합니다.

이미 빌드된 서비스만 재시작하거나 중지할 수 있습니다.

```powershell
docker compose --env-file .env.demo -p bionex-demo -f compose.yaml -f compose.demo.yaml up -d
docker compose --env-file .env.demo -p bionex-demo -f compose.yaml -f compose.demo.yaml ps
docker compose --env-file .env.demo -p bionex-demo -f compose.yaml -f compose.demo.yaml down
```

`down` 후에도 데이터와 관리자 계정은 유지됩니다.

## 시연 계정

최초 실행 시 생성한 공통 시연 관리자 비밀번호는 `.env.demo`의 `DEMO_ADMIN_PASSWORD`에서 확인합니다.
현재 PC의 접속 정보는 `.demo-data/demo-credentials.txt`에도 저장되어 있습니다.

| 화면 | 계정 또는 접속 방법 |
| --- | --- |
| 통합관리자 | `seed.control` |
| 거점관리자 | `seed.hub01`부터 `seed.hub39`까지, `seed.hub01`은 카메라 연동 시설 |
| 운전자 | [운전자 화면](https://localhost/driver)의 실제 휴대전화 본인인증 시작 버튼 |

프론트엔드는 기존 운영 빌드를 사용하며 본인인증과 공공데이터 갱신에는 기존 로컬 연동 설정을 사용합니다.

## 시연 데이터

| 업무 데이터 | 최초 적재 건수 |
| --- | ---: |
| 등록 차량 | 4,000 |
| 운전자 및 관리자 | 2,840 |
| 시설 (거점 225, 통제초소 180, 축산시설 51) | 456 |
| 차량 출입 기록 | 12,443 |
| 소독 및 필증 | 5,930 |
| 차량 운행 | 6,130 |
| 위반 조치 및 필증 재출력 | 166 |
| 알림 | 10 |
| **업무 데이터 합계** | **31,975** |
| GPS 기록 | 53,381 (당일 운행 기준) |
| 설비 데이터 | 0 |

등록 차량 유형은 제공된 19개 유형별 등록대수 비중을 4,000대로 환산했습니다. 지역은 전국 17개 시·도에
고르게 분산했습니다. 인식 이력과 등록 동의 등 업무 데이터의 연결 정보도 함께 구성되어 있습니다.

통합관리자의 **차량 이동 경로 조회**는 기본 당일 경로를 표시합니다. 시연 초기화 시 자정을 지나 출발 지점이
누락된 운행은 실제 시설을 연결하는 35분 이내의 도로 경로로 갱신합니다. GPS 등록 차량 130대 중
129대는 [OpenStreetMap](https://www.openstreetmap.org/copyright) 도로 형상을 [OSRM](https://project-osrm.org/)
으로 조회한 합성 경로를 사용하며, 실제 거점소독시설·통제초소와 시연용 축산시설의 출입 기록에 연결되어 있습니다.
소독 기록 5,930건, 거점 출입 6,129건, 통제초소 출입 129건 및 거점관리자 39개 계정도 공공시설에 연결됩니다.
소독필증의 유효·만료 상태와 방역 판정을 맞추고 시·도별 만료 사례를 균형 있게 구성합니다.
시연 당일에는 기존 업무 이력을 활용하여 각 거점관리자의 대시보드와 출입 이력에 당일 처리 기록을 제공합니다.

**마지막 페이지의 마지막 차량번호 `99하9999`**는 첨부 GPS에서 2026년 12월 18일 07:31~07:41 구간의
유효 좌표 25개를 사용합니다. 측정 간격과 위치를 유지하고 기록 시각을 시연일로 이동합니다.
원본이 분 단위여서 같은 분의 기록은 원본 행 순서에 따라 초 단위로 배치했습니다.
실측 좌표가 들어 있는 생성 CSV는 `.demo-data/`에 로컬 보관합니다.

## AI 및 카메라

AI 모델은 Docker에서 CPU 추론으로 초기화됩니다. 기존 로컬 AI 설정에 있던 카메라 영상 주소는
`.env.demo`의 `CAMERA_SOURCE_URL`에 설정됩니다. 거점관리자 `seed.hub01`의 시설에서 카메라를 조회합니다.
카메라 주소가 변경되면 `.env.demo`를 수정한 후 AI 서비스를 다시 생성합니다.

```powershell
docker compose --env-file .env.demo -p bionex-demo -f compose.yaml -f compose.demo.yaml up -d ai-backend
```

카메라와 초음파 센서의 실제 작동을 시연하려면 해당 장비의 네트워크 연결과 전원을 확인해야 합니다.
