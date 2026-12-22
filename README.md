# mseok-frontend

This template should help get you started developing with Vue 3 in Vite.

## Recommended IDE Setup

[VS Code](https://code.visualstudio.com/) + [Vue (Official)](https://marketplace.visualstudio.com/items?itemName=Vue.volar) (and disable Vetur).

## Recommended Browser Setup

- Chromium-based browsers (Chrome, Edge, Brave, etc.):
  - [Vue.js devtools](https://chromewebstore.google.com/detail/vuejs-devtools/nhdogjmejiglipccpnnnanhbledajbpd)
  - [Turn on Custom Object Formatter in Chrome DevTools](http://bit.ly/object-formatters)
- Firefox:
  - [Vue.js devtools](https://addons.mozilla.org/en-US/firefox/addon/vue-js-devtools/)
  - [Turn on Custom Object Formatter in Firefox DevTools](https://fxdx.dev/firefox-devtools-custom-object-formatters/)

## Customize configuration

See [Vite Configuration Reference](https://vite.dev/config/).

## Project Setup

```sh
npm install
```

### 프론트엔드 단독 개발 및 테스트 (Mock)

백엔드, AI 백엔드, PostgreSQL을 실행하지 않고 프론트엔드에서 제공하는 시연 데이터로 개발합니다.

```sh
npm run dev:mock
```

1. [관리자 로그인](http://localhost:5173/)에서 `테스트 계정 선택`을 펼치고 관리자 또는 거점소독시설 관리자 계정을 선택합니다.
2. [운전자 서비스](http://localhost:5173/driver)에서는 테스트용 본인인증 후 소독필증 조회와 내 차량 관리에서 모의 운행 시작·종료를 진행합니다.
3. 화면의 목록, 검색, 상세 조회, 소독필증 발급 및 차량번호 정정 등의 동작을 시연 데이터로 테스트할 수 있습니다.

`dev:mock`은 `.env.mock`의 `VITE_API_MODE=demo`를 사용합니다. 지도 배경 및 마커를 브라우저에서 확인하려면 아래 카카오맵 JavaScript 키 설정이 필요합니다.
자동 테스트는 지도 SDK까지 모의 처리하므로 별도의 서버나 API 키 없이 `npm run test:unit -- --run`으로 실행할 수 있습니다.

같은 내부 네트워크의 다른 PC나 휴대전화에서도 `npm run dev` 또는 `npm run dev:mock` 실행 후 Vite가 표시하는 `Network` 주소로 접속할 수 있습니다. 예를 들어 개발 PC의 내부 IP가 `192.168.0.10`이면 `http://192.168.0.10:5173`으로 접속합니다.

### 로컬에서 백엔드와 함께 실행

1. 백엔드의 로컬 PostgreSQL과 `.env`를 준비한 뒤 백엔드 폴더에서 `.\gradlew.bat bootRun`을 실행합니다.
2. 프론트엔드에서 `npm run dev`를 실행합니다. Vite가 `/api` 요청을 `http://127.0.0.1:8080`으로 전달합니다. 백엔드 주소가 다르면 `.env.example`을 `.env.local`로 복사하고 `API_PROXY_TARGET`을 수정합니다.
3. 기본 주소 `/`에서 백엔드에 등록된 통합관리자 또는 거점관리자 계정으로 로그인합니다. 관리자와 운전자 모두 같은 탭에서는 새로고침해도 인증이 복원됩니다. 탭을 닫은 뒤 새로 열면 다시 인증합니다.
4. 운전자 서비스는 `/driver`에서 엽니다. 합성 데이터로 검증할 때는 백엔드에 `AUTH_MOCK_IDENTITY_ENABLED=true`를 지정하고 PortOne 비밀키를 비웁니다. 프론트엔드 `.env.local`에 `VITE_MOCK_DRIVER_IDENTITY=true`를 지정합니다.

#### 카카오맵

카카오디벨로퍼스 앱에서 카카오맵을 활성화하고 JavaScript 키의 SDK 도메인에 `http://localhost:5173`과 배포 주소를 등록합니다. 프론트엔드 `.env.local`의 `VITE_KAKAO_MAP_APP_KEY`에 JavaScript 키를 설정한 뒤 Vite를 다시 실행합니다. [카카오 지도 Web SDK 가이드](https://apis.map.kakao.com/web/guide/)

이동 경로 시연은 백엔드 로컬 DB에 `scripts/seed-gps-routes.sql`을 적용한 뒤 통합관리자 화면의 차량 이동 경로 조회에서 `가상경로`를 검색합니다. 시드 실행일(KST)과 해당 차량을 선택하면 경로를 볼 수 있습니다.

#### 실제 휴대전화로 운전자 및 관리자 본인인증 테스트

1. PortOne 관리자콘솔의 **결제 연동 → 연동 정보 → 채널 관리**에서 **테스트 연동 → KG이니시스 → 본인인증 통합인증** 채널을 추가합니다. 테스트 MID로 `MIIiasTest`를 선택하고 같은 상점의 **Store ID**와 **채널 키**를 확인합니다. [KG이니시스 테스트 채널 설정](https://help.portone.io/content/inicis)
2. 프론트엔드 `.env.local`에 `VITE_PORTONE_STORE_ID`, `VITE_PORTONE_CHANNEL_KEY`, `VITE_API_MODE=api`, `VITE_MOCK_DRIVER_IDENTITY=false`를 설정한 뒤 `npm run dev`를 다시 실행합니다.
3. 백엔드 `.env`에 같은 상점의 `PORTONE_STORE_ID`, `PORTONE_API_SECRET`, `AUTH_MOCK_IDENTITY_ENABLED=false`를 설정합니다. 백엔드 설정을 바꾼 경우 `bootRun`을 다시 실행합니다. **V2 API Secret은 백엔드 `.env`에만** 저장합니다. [PortOne V2 API 인증](https://developers.portone.io/api/rest-v2/overview?v=v2)
4. [운전자 서비스](http://localhost:5173/driver)에서 **본인인증 시작**을 눌러 인증을 완료한 뒤 서비스를 선택합니다. 인증창에서 지원되는 수단을 선택해 본인 명의 휴대전화로 완료합니다. 이름, 생년월일, 인증번호 등 요청받은 값은 인증창에 직접 입력합니다.
5. 운전자 서비스 화면이 열리면 서버 검증과 세션 발급이 완료된 것입니다. 처음 인증한 전화번호에 연결된 차량이 없으면 소독필증 조회 화면에서 미등록 안내가 표시됩니다. 로그아웃하면 PASS 본인인증 화면에서 새 인증을 테스트할 수 있습니다. 운행 시작·종료는 백엔드 API 확정 전까지 Mock 모드에서 지원합니다.

운전자 직접 차량 등록 및 이동경로 사전 등록은 종료되었습니다. 운전자 차량 목록은 `GET /me/vehicles`를, 통합관리자 차량 등록 정보 및 경로 조회는 기존 `GET /admin/vehicles`와 차량별 GPS 경로 조회 API를 사용합니다. 최초 차량 등록 주체·방법, 운행 시작·종료·상태 조회 API, 출발·도착 이벤트 생성 및 운행 버튼 미선택 정책은 백엔드 담당자와 확정해야 합니다.

관리자는 로그인 화면의 **비밀번호 찾기 → 아이디 입력 → 본인인증 시작**에서 같은 KG이니시스 채널을 사용합니다. 계정에 등록된 이름·휴대전화 번호가 실제 인증 결과와 일치하면 새 비밀번호를 설정할 수 있습니다. 관리자 재설정에는 V14 DB 마이그레이션을 적용한 백엔드가 필요합니다.

휴대전화 브라우저로 직접 접속할 때는 기기에서 접근 가능한 HTTPS 주소를 사용합니다. 인증 후 같은 브라우저 탭의 접속 주소로 복귀합니다. [PortOne 본인인증 연동 안내](https://developers.portone.io/opi/ko/extra/identity-verification/readme-v2?v=v2)

#### 번호판 인식 화면에서 MJPEG 카메라 재생

AI 백엔드에서 `CAMERA_RELAY_SOURCE_URL`에 Pi의 MJPEG 영상 주소를 지정해 중계를 실행하고 `CAMERA_RELAY_PLAYBACK_BASE_URL`에는
`http://localhost:5173`처럼 브라우저에서 여는 프론트엔드 주소를 지정합니다. Spring의
`FIELD_SERVICE_BASE_URL`과 프론트엔드의 `CAMERA_PLAYBACK_PROXY_TARGET`에는 AI 백엔드 주소를 지정합니다.
카메라가 등록된 시설의 거점관리자로 `VITE_API_MODE=api` 화면에 로그인한 뒤 **번호판 인식**에서
**카메라 조회 → 카메라 선택 → 영상 연결** 순서로 진행합니다. 원본 프레임이 실시간으로 갱신되며 번호판 인식 요청도 같은 연결을 사용합니다.

운영에서는 HTTPS와 동일 사이트 구성을 사용합니다. 같은 주소에서 제공하면 웹 서버가 `/api`를 백엔드로 전달합니다. 같은 사이트의 별도 출처에서 API를 제공하면 `VITE_API_BASE_URL`에 `/api`를 포함한 전체 주소를 지정하고, 백엔드 `CORS_ALLOWED_ORIGINS`에 프론트엔드의 정확한 출처를 등록합니다.

### Compile and Minify for Production

```sh
npm run build
```

### Run Unit Tests with [Vitest](https://vitest.dev/)

```sh
npm run test:unit -- --run
```

### Lint JavaScript, Vue, CSS and SCSS

```sh
npm run lint
```

Run only the stylesheet checks with `npm run lint:style`. Stylelint checks the CSS and SCSS files under `src`.

Run `npm run format` to apply Prettier or `npm run format:check` to check formatting without editing files.

Use UnoCSS utility classes such as `flex`, `gap-4` and `p-6` directly in Vue templates.
