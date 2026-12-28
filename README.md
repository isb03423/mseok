# BIONEX 프론트엔드

축산차량의 출입 이력, 소독필증, 방역 미이행 현황을 관리하는 BIONEX 방역 관제 시스템의 웹 애플리케이션입니다.
Spring Boot 백엔드와 연동하며, 거점소독시설의 차량번호 인식에는 AI 백엔드와 현장 카메라를 사용합니다.

## 주요 기능

| 사용자 | 제공 기능 |
| --- | --- |
| 통합관리자 | 종합현황, 사용자 관리(축산관계시설 관리자 등록 포함), 차량 등록 정보·출입 이력·이동 경로 조회, 방역시설 현황, 방역 미이행 탐지, 방역통계 |
| 거점소독시설 관리자 | 종합현황, 실시간 카메라 영상, 번호판 자동·수동 인식 및 정정, 미등록 차량 출입 판정, 소독필증 작성·발급, 출입 이력 조회 |
| 축산관계시설 관리자 | 휴대전화 본인인증, 담당 시설 도착 차량 조회, 소독필증 상세, 진입 승인·거절, 도착 알림 반영 |
| 운전자 | 휴대전화 본인인증, 소독필증 조회, 내 차량 관리, 운행 시작·종료 및 GPS 이동 경로 기록 |

## 기술 스택

| 구분 | 기술 |
| --- | --- |
| 프레임워크 및 빌드 | Vue 3, JavaScript, Vite |
| 라우팅 및 HTTP 통신 | Vue Router, Axios |
| UI 및 스타일 | Element Plus, UnoCSS, CSS, Lucide |
| 지도 및 시각화 | Kakao Maps JavaScript API, Vue ECharts, Apache ECharts |
| 실시간 데이터 | SSE (Server-Sent Events), MJPEG |
| 본인인증 | PortOne V2, KG이니시스 통합인증 |
| 테스트 및 코드 검사 | Vitest, Vue Test Utils, ESLint, Oxlint, Stylelint, Prettier |
| 배포 | Docker, Caddy |

## 프로젝트 구조

```text
src/
├── api/           # API 연동 및 Mock 데이터
├── assets/        # 이미지, 폰트, 공통 CSS와 테마
├── components/    # 공통 및 업무별 Vue 컴포넌트
├── composables/   # 데이터 조회, SSE 연결, GPS 추적 등 공통 로직
├── constants/     # 공통 상수
├── layouts/       # 관리자 콘솔 레이아웃
├── router/        # 페이지 진입 경로 설정
├── utils/         # 지도, 알림 및 공통 처리 함수
├── views/         # 관리자 및 운전자 화면
├── __tests__/     # 단위 및 컴포넌트 테스트
├── App.vue        # 루트 컴포넌트
└── main.js        # 앱 진입점 및 공통 스타일 등록
```

## 개발 환경 및 실행 방법

- Node.js 22.18.0 이상(22.x) 또는 24.12.0 이상 (`package.json` 기준), npm
- 프론트엔드 프로젝트 루트에서 명령을 실행합니다. 의존성 버전은 `package-lock.json`으로 관리합니다.

```sh
npm ci
```

| 개발 주소 | 접속 화면 |
| --- | --- |
| [http://localhost:5173/](http://localhost:5173/) | 통합관리자·거점소독시설 관리자 로그인 |
| [http://localhost:5173/driver](http://localhost:5173/driver) | 운전자 서비스 |
| [http://localhost:5173/livestock](http://localhost:5173/livestock) | 축산관계시설 관리자 |

### 환경변수

로컬 설정 파일이 없으면 [`.env.example`](.env.example)을 `.env.local`로 복사한 뒤 필요한 항목을 지정합니다.
설정을 변경한 뒤 개발 서버를 다시 실행합니다.

| 변수 | 기본값 및 용도 |
| --- | --- |
| `API_PROXY_TARGET` | `http://127.0.0.1:8080`, 개발 서버의 Spring Boot API 프록시 대상 |
| `CAMERA_PLAYBACK_PROXY_TARGET` | MJPEG 및 탐지 상태 스트림을 중계할 AI 백엔드 주소 |
| `VITE_API_BASE_URL` | `/api`, 백엔드 API 기본 경로 |
| `VITE_API_MODE` | `api`, 백엔드 연동 모드 (`demo`는 Mock 모드) |
| `VITE_KAKAO_MAP_APP_KEY` | 카카오맵 JavaScript 키 |
| `VITE_PORTONE_STORE_ID` | PortOne 상점 ID |
| `VITE_PORTONE_CHANNEL_KEY` | PortOne KG이니시스 통합인증 채널 키 |
| `VITE_MOCK_DRIVER_IDENTITY` | `false`, 개발 백엔드의 모의 본인인증 사용 여부(운전자·축산관계시설 관리자, 개발 서버에서만 적용) |

`VITE_`로 시작하는 환경변수는 브라우저에 공개됩니다. API Secret과 서비스 간 공유 키는 각 백엔드의 환경변수로 관리합니다.

### 프론트엔드 단독 개발 및 테스트 (Mock)

백엔드, AI 백엔드, PostgreSQL을 실행하지 않고 프론트엔드에서 제공하는 시연 데이터로 개발합니다.

```sh
npm run dev:mock
```

1. [관리자 로그인](http://localhost:5173/)에서 [`src/api/adminDemoAuth.js`](src/api/adminDemoAuth.js)의
   `ADMIN_DEMO_LOGINS`에 정의된 관리자 또는 거점소독시설 관리자 시연 계정으로 로그인합니다.
2. [운전자 서비스](http://localhost:5173/driver)에서는 테스트용 본인인증 후 소독필증을 조회할 수 있습니다. 내 차량 관리에서 도착지를 선택해 모의 운행을 시작하고 종료합니다.
3. [축산관계시설 관리자](http://localhost:5173/livestock)에서는 본인인증 시작을 누르면 시연 계정으로 열리며, 도착 차량과 필증 확인, 진입 승인·거절을 진행합니다.
4. 통합관리자의 **사용자 관리**에서 축산관계시설 관리자 등록·변경을 확인합니다. 시연 데이터에서 등록한 관리자는 `/livestock` 시연 계정과 연결되지 않습니다.
5. 화면의 목록, 검색, 상세 조회, 소독필증 발급 및 차량번호 정정 등의 동작을 시연 데이터로 테스트할 수 있습니다.

`dev:mock`은 `.env.mock`의 `VITE_API_MODE=demo`를 사용합니다. 지도 배경 및 마커를 브라우저에서 확인하려면 아래 카카오맵 JavaScript 키 설정이 필요합니다.
자동 테스트는 지도 SDK까지 모의 처리하므로 별도의 서버나 API 키 없이 `npm run test:unit -- --run`으로 실행할 수 있습니다.

같은 내부 네트워크의 다른 PC나 휴대전화에서도 `npm run dev` 또는 `npm run dev:mock` 실행 후
Vite가 표시하는 `Network` 주소로 접속할 수 있습니다. 예를 들어 개발 PC의 내부 IP가 `192.168.0.10`이면
`http://192.168.0.10:5173`으로 접속합니다.

### 로컬에서 백엔드와 함께 실행

1. 백엔드의 로컬 PostgreSQL과 `.env`를 준비한 뒤 백엔드 폴더에서 `.\gradlew.bat bootRun`을 실행합니다.
2. 프론트엔드에서 `npm run dev`를 실행합니다. Vite가 `/api` 요청을 `http://127.0.0.1:8080`으로 전달합니다.
   백엔드 주소가 다르면 `.env.local`의 `API_PROXY_TARGET`을 수정합니다.
3. 기본 주소 `/`에서 백엔드에 등록된 통합관리자 또는 거점관리자 계정으로 로그인합니다.
   관리자와 운전자 모두 같은 탭에서는 새로고침해도 인증이 복원됩니다. 탭을 닫은 뒤 새로 열면 다시 인증합니다.
4. 운전자 서비스는 `/driver`에서 엽니다. 합성 데이터로 검증할 때는 백엔드에 `AUTH_MOCK_IDENTITY_ENABLED=true`를
   지정하고 PortOne 비밀키를 비웁니다. 프론트엔드 `.env.local`에 `VITE_MOCK_DRIVER_IDENTITY=true`를 지정합니다.
5. 축산관계시설 관리자는 `/livestock`에서 로그인합니다. 통합관리자의 **사용자 관리**에서 이름, 휴대전화 번호, 담당 시설을 먼저 등록해야 합니다.
   모의 본인인증은 `01000009201` 계정으로 로그인합니다. 시드 적용 방법은 [백엔드 README](../backend/README.md)를 참고합니다.

#### 카카오맵

카카오디벨로퍼스 앱에서 카카오맵을 활성화하고 JavaScript 키의 SDK 도메인에 `http://localhost:5173`과 배포 주소를 등록합니다.
프론트엔드 `.env.local`의 `VITE_KAKAO_MAP_APP_KEY`에 JavaScript 키를 설정한 뒤 Vite를 다시 실행합니다.
[카카오 지도 Web SDK 가이드](https://apis.map.kakao.com/web/guide/)

이동 경로 시연은 백엔드 로컬 DB에 `scripts/seed-gps-routes.sql`을 적용한 뒤 통합관리자 화면의
차량 이동 경로 조회에서 `가상경로`를 검색합니다. 시드 실행일(KST)과 해당 차량을 선택하면 경로를 볼 수 있습니다.

#### 실제 휴대전화로 운전자 및 관리자 본인인증 테스트

1. PortOne 관리자콘솔의 **결제 연동 → 연동 정보 → 채널 관리**에서 **테스트 연동 → KG이니시스 → 본인인증 통합인증**
   채널을 추가합니다. 테스트 MID로 `MIIiasTest`를 선택하고 같은 상점의 **Store ID**와 **채널 키**를 확인합니다.
   [KG이니시스 테스트 채널 설정](https://help.portone.io/content/inicis)
2. 프론트엔드 `.env.local`에 `VITE_PORTONE_STORE_ID`, `VITE_PORTONE_CHANNEL_KEY`, `VITE_API_MODE=api`,
   `VITE_MOCK_DRIVER_IDENTITY=false`를 설정한 뒤 `npm run dev`를 다시 실행합니다.
3. 백엔드 `.env`에 같은 상점의 `PORTONE_STORE_ID`, `PORTONE_API_SECRET`, `AUTH_MOCK_IDENTITY_ENABLED=false`를
   설정합니다. 백엔드 설정을 바꾼 경우 `bootRun`을 다시 실행합니다. **V2 API Secret은 백엔드 `.env`에만** 저장합니다.
   [PortOne V2 API 인증](https://developers.portone.io/api/rest-v2/overview?v=v2)
4. [운전자 서비스](http://localhost:5173/driver)에서 **본인인증 시작**을 눌러 인증을 완료한 뒤 서비스를 선택합니다.
   인증창에서 지원되는 수단을 선택하고 본인 명의 휴대전화로 인증을 완료합니다.
   이름, 생년월일, 인증번호 등 요청받은 값은 인증창에 직접 입력합니다.
5. 운전자 서비스 화면이 열리면 서버 검증과 세션 발급이 완료된 것입니다. 처음 인증한 전화번호에 연결된 차량이 없으면
   소독필증 조회 화면에서 미등록 안내가 표시됩니다. 로그아웃하면 본인인증 화면에서 새 인증을 테스트할 수 있습니다.

관리자는 로그인 화면의 **비밀번호 찾기 → 아이디 입력 → 본인인증 및 확인 → 본인인증 시작**에서 같은 KG이니시스 채널을
사용합니다. 계정에 등록된 이름·휴대전화 번호가 실제 인증 결과와 일치하면 새 비밀번호를 설정할 수 있습니다.
백엔드는 필요한 DB 마이그레이션이 적용된 상태로 실행합니다.

휴대전화 브라우저로 직접 접속할 때는 기기에서 접근 가능한 HTTPS 주소를 사용합니다. 인증 후 같은 브라우저 탭의 접속 주소로 복귀합니다.
[PortOne 본인인증 연동 안내](https://developers.portone.io/opi/ko/extra/identity-verification/readme-v2?v=v2)

#### 운전자 운행 및 GPS 이동 경로 기록

내 차량 관리에서 Mock과 API 모드 모두 같은 운행 시작·종료 버튼을 사용합니다.
운행을 시작할 때는 확인창에서 도착지(축산관계시설)를 선택합니다. 출발지는 시설 목록의 첫 거점소독시설로 지정됩니다.
차량 카드에는 소독필증 조회·발급이력 확인 버튼이 없으며, 소독필증은 운전자 첫 화면의 **소독필증 조회**에서 확인합니다.

운영 모드에서 운전자 차량 목록은 `GET /me/vehicles`, 운행 상태는 `GET /me/travel-plans`, 시설 선택 목록은 `GET /me/travel-facilities`,
운행 시작은 `POST /me/vehicles/{vehicleId}/travel-plan`,
운행 종료는 `POST /me/vehicles/{vehicleId}/travel-plan/{planId}/finish`를 사용합니다.
축산관계시설에서 진입 승인으로 필증이 사용 완료되면 해당 차량의 ‘도착지 선택’ 버튼이 표시됩니다.
선택한 시설 ID를 `POST /me/vehicles/{vehicleId}/travel-plan/{planId}/next`로 전송하며,
응답에 포함된 새 운행 ID로 GPS를 이어서 기록합니다. 취소하거나 저장에 실패하면 다시 선택할 수 있습니다.

통합관리자 차량 등록 정보는 `GET /admin/vehicles`로 조회합니다.
차량 이동 경로 조회는 `GET /admin/gps/route-vehicles`로 차량 목록을 불러오고 `GET /admin/vehicles/{vehicleId}/gps-tracks`로 선택한 차량의 경로를 조회합니다.
두 요청 모두 이동 기간과 방문 시설 지역을 적용합니다. 기간을 비우면 한국 시간 기준 오늘을 조회합니다.

운행 변경 SSE(`GET /me/travel-plans/stream`)와 연결·재연결 시 운행 상태를 갱신합니다.
운행 시작 후 브라우저 위치 권한을 허용하면 `POST /me/travel-plans/{planId}/gps-tracks`로 이동 경로를 기록합니다.
번호판 인식으로 운행이 자동 시작된 경우에도 운행 차량이 한 대라면 GPS 추적이 시작됩니다.
여러 차량이 운행 중이면 본인 차량 관리에서 GPS 추적할 차량을 선택할 수 있습니다.
같은 탭에서 새로고침하면 해당 운행의 위치 추적을 복원하며, 운행 종료 또는 로그아웃 시 중지합니다.
휴대전화에서는 HTTPS로 접속하고 운행 중 브라우저를 열어 두어야 합니다.

#### 번호판 인식 화면에서 MJPEG 카메라 재생

AI 백엔드에서 `CAMERA_SOURCE_URL`에 Pi의 MJPEG 영상 주소를 지정하고 `CAMERA_PLAYBACK_BASE_URL`에는
`https://localhost`처럼 브라우저에서 여는 프론트엔드 주소를 지정합니다. 자동 인식 결과를 저장하려면
AI 백엔드의 `BACKEND_BASE_URL`에 Spring Boot 주소를 설정합니다. Spring의 `FIELD_SERVICE_BASE_URL`과
프론트엔드의 `CAMERA_PLAYBACK_PROXY_TARGET`에는 AI 백엔드 주소를 지정합니다.

카메라가 등록된 시설의 거점관리자로 `VITE_API_MODE=api` 화면에 로그인한 뒤 **번호판 인식·필증 작성** 메뉴를 엽니다.
화면에서 등록된 카메라 목록을 조회해 첫 번째 카메라에 자동 연결합니다. 영상 또는 상태 연결에 문제가 발생하면 재연결 버튼이 표시됩니다.
AI 백엔드가 YOLO 탐지 박스를 표시한 MJPEG 영상을 재생하며 번호판 인식 요청도 같은 카메라 연결을 사용합니다.

Pi의 초음파 센서에서 보정 거리가 10~20cm에 도달하면 AI 백엔드가 자동으로 인식하고 Spring에 결과를 저장합니다.
영상이 연결된 화면은 서명된 `detections.sse` 연결로 거리와 인식 상태를 수신하고,
감지 ID의 OCR 결과가 준비되면 수동 인식 버튼과 같은 API를 호출합니다.
같은 감지의 OCR 결과와 이벤트 키를 사용해 중복 인식을 방지합니다.
번호판 인식 화면은 SSE `GET /api/hub/plate-events/stream`의 갱신 신호를 받고 기존 조회 API에서 결과를 가져옵니다.
필증 작성 중인 화면은 새 인식 결과를 보관했다가 업무가 끝나면 반영합니다. SSE가 끊기면 주기적 조회로 복구하며 수동 인식 버튼도 사용할 수 있습니다.

동일 출처와 브라우저 프로필에서 번호판 SSE는 시설별, 초음파 상태 SSE는 시설·카메라별, 알림 SSE는 로그인 계정별로 공유합니다.
대표 탭이 종료되면 열린 탭이 연결을 이어받으며 각 탭은 자체 인증 및 영상 세션 만료 시각을 유지합니다.
Web Locks와 BroadcastChannel을 사용할 수 없는 환경에서는 기존 독립 SSE 연결을 사용합니다.

#### 여러 카메라 화면을 동시에 사용하는 HTTP/2 개발 환경

HTTP/1.1에서는 동일 브라우저 출처의 영상과 SSE가 6개 연결을 점유하면 번호판 인식·조회 요청이 대기할 수 있습니다.
Vite를 HTTPS로 실행하면 HTTP/2 연결에서 여러 요청과 스트림을 동시에 처리할 수 있습니다.

1. 최초 실행 시 로컬 HTTPS 인증서를 생성하고 신뢰할 수 있게 등록합니다. Windows에서 Git for Windows의 OpenSSL을 사용할 수 있습니다.

    ```powershell
    New-Item -ItemType Directory -Force .certs.local
    $opensslPath = Join-Path $env:ProgramFiles 'Git\usr\bin\openssl.exe'
    & $opensslPath req -x509 -newkey rsa:2048 -sha256 -nodes -days 365 `
        -keyout .certs.local/localhost-key.pem -out .certs.local/localhost.pem `
        -subj '/CN=localhost' -addext 'subjectAltName=DNS:localhost' `
        -addext 'basicConstraints=critical,CA:FALSE' -addext 'extendedKeyUsage=serverAuth'
    Import-Certificate -FilePath .certs.local/localhost.pem -CertStoreLocation Cert:\CurrentUser\Root
    ```

    인증서와 개인 키는 Git에서 제외되는 `.certs.local`에 보관합니다. 인증서가 만료되면 다시 생성하고 등록합니다.

2. Spring `.env`의 `CORS_ALLOWED_ORIGINS`에 `https://localhost`를 추가하고 AI 백엔드 `.env`의
   `CAMERA_PLAYBACK_BASE_URL`을 `https://localhost`로 변경한 뒤 두 서비스를 다시 실행합니다.
   Vite의 `CAMERA_PLAYBACK_PROXY_TARGET`은 기존 AI 백엔드 주소를 유지합니다.
3. 프론트엔드에서 `npm run dev:https`를 실행합니다. 기본 HTTPS 포트 443을 사용합니다.
4. [HTTPS 개발 화면](https://localhost/)에서 로그인하고 번호판 인식 화면을 사용합니다. 브라우저 DevTools의 Network에서 Protocol이 `h2`인지 확인합니다.

카카오맵을 사용하는 경우 JavaScript 키의 SDK 도메인에 `https://localhost`도 등록합니다.
기존 HTTP 개발 주소의 브라우저 연결 제한을 해소하려면 HTTPS 개발 화면으로 접속해야 합니다.

운영에서는 HTTPS와 동일 사이트 구성을 사용합니다. 같은 주소에서 제공하면 웹 서버가 `/api`를 백엔드로 전달합니다.
같은 사이트의 별도 출처에서 API를 제공하면 `VITE_API_BASE_URL`에 `/api`를 포함한 전체 주소를 지정하고,
백엔드 `CORS_ALLOWED_ORIGINS`에 프론트엔드의 정확한 출처를 등록합니다.

## 빌드 및 검증

| 명령어 | 용도 |
| --- | --- |
| `npm run build` | 운영용 빌드 (`dist/`에 결과물 생성) |
| `npm run preview` | 빌드 결과 미리보기 |
| `npm run test:unit -- --run` | Vitest 단위·컴포넌트 테스트 실행 |
| `npm run lint` | Oxlint, ESLint, Stylelint 실행 (JavaScript·Vue 자동 수정 포함) |
| `npm run lint:style` | `src/`의 CSS 및 SCSS 스타일 검사 |
| `npm run format` | Prettier 포맷 적용 |
| `npm run format:check` | 포맷 검사 |

Docker 배포 시 `Dockerfile`에서 운영용 빌드를 생성하고 Caddy가 정적 파일을 제공합니다.
기본 `Caddyfile`은 `/api` 요청을 Spring Boot로 전달합니다. AI 영상 중계를 사용하는 배포에서는 `/camera-playback/` 프록시 설정도 필요합니다.

## 개발 규칙

팀 공통 및 프론트엔드 개발 규칙은 [AGENTS.md](AGENTS.md)와 [프론트엔드 코딩 규칙](.ai/rules/frontend.md)을 참고합니다.
공통 스타일은 `src/assets/styles/`에서 관리하고 배치 및 간격에는 UnoCSS 유틸리티 클래스를 사용합니다.
