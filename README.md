# 백엔드

## 로컬 실행

Java 21과 PostgreSQL을 사용합니다. `.env.example`을 `.env`로 복사해 DB 접속 정보와 `JWT_SECRET`을 채운 뒤 실행합니다. 애플리케이션은 작업 디렉터리의 `.env`를 읽고, 같은 이름의 OS 환경변수가 있으면 환경변수를 우선합니다. `.env`는 Git에 올리지 않습니다.

| 변수 | 설명 |
| --- | --- |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | PostgreSQL 접속 정보 |
| `JWT_SECRET` | Base64로 인코딩한 32바이트 이상의 서명 키 |
| `JWT_ACCESS_TOKEN_EXPIRATION`, `JWT_REFRESH_TOKEN_EXPIRATION` | 토큰 만료 시간(기본 `30m`, `14d`) |
| `GPS_API_KEY` | GPS 수집 API 전용 키 |
| `CORS_ALLOWED_ORIGINS` | 허용할 프론트엔드 Origin, 쉼표 구분(기본 `http://localhost:5173,https://localhost`) |
| `SWAGGER_ENABLED` | Swagger UI·API 문서 노출 여부. 운영에서는 `false` |

실행 후 Swagger UI는 `http://localhost:8080/swagger-ui.html`에서 확인합니다.

```powershell
.\gradlew.bat bootRun
```

Flyway는 애플리케이션 시작 시 `src/main/resources/db/migration/`의 버전별 SQL 파일을 적용합니다. Hibernate는 적용된 스키마를 검증합니다.

## 코드 검증

Docker를 실행한 상태에서 `build`를 실행하면 Spotless, Checkstyle, PostgreSQL Testcontainers 테스트가 함께 실행됩니다.

```powershell
.\gradlew.bat spotlessApply
.\gradlew.bat clean build
```

macOS와 Linux에서는 `./gradlew`를 사용합니다.

## 출입 판정과 현장 연계

판정과 필증 발급에는 판정 시각에 적용되는 `judgment_policy` 행이 필요합니다. Flyway V24는 적용 중인 기준이 없을 때 초기 기본 기준(유효기간 24시간, 재소독 기간 72시간, 탐지 신뢰도 0.50, OCR 신뢰도 0.80, 중복 차단 10초)을 자동 등록합니다. 운영 기준값은 팀에서 확정한 값으로 갱신해 사용합니다. PostgreSQL 통합 테스트는 별도 컨테이너에 합성 기준값을 생성합니다.

Flyway V27부터 신규 소독필증번호는 `시설ID + 발급일(yyyyMMdd, KST) + 시설별 일일 순번(6자리)`을 붙여 발급합니다. 시설 ID 12의 2026년 12월 22일 첫 발급은 `1220261222000001`입니다. 기존 필증번호와 재출력 번호는 보존합니다. V27은 기존 DB에 순번 관리 테이블을 추가하고 필증번호 컬럼을 확장합니다. 기존 환경에서는 백엔드 재시작 시 자동 적용되며, 이전 버전으로 되돌릴 때도 이미 발급된 번호와 순번 테이블을 보존합니다.

Flyway V28은 `disinfection`에 `disinfection_zone_type`, `region_name` 컬럼을 추가합니다. 소독 완료 요청은 `disinfectionZoneType`(쉼표와 공백으로 연결한 선택값)과 `regionName`(기타 선택 시 입력한 지역명)을 선택 항목으로 받습니다. 필증 조회 및 재출력에서도 두 값을 반환합니다. 기존 필증의 새 컬럼은 NULL이며, 백엔드 재시작 후 프론트엔드를 함께 갱신합니다.

저신뢰도로 인식된 번호판이 아직 출입 기록에 확정되지 않았다면 인식 이벤트 및 상세 응답의 `candidateRegistered`로 등록 번호 일치 여부를 제공합니다. 관리자가 번호를 확인해 방문 기록에 반영하면 기존 `registered` 필드가 확정된 차량 등록 상태를 반환합니다.

`FIELD_SERVICE_KEY`에 서비스 간 공유 키를 설정합니다. AI 백엔드에도 동일한 키를 설정하고 Java 백엔드의 `FIELD_SERVICE_BASE_URL`에 AI 백엔드 URL을 넣습니다. 내부 API 호출 시 `X-Service-Key` 헤더로 인증합니다. 영상 중계, OCR과 예측 모델의 설정은 AI 백엔드의 README에서 확인할 수 있습니다.

AI 백엔드는 초음파 자동 인식 결과를 `POST /internal/plate-events`에 전송합니다. 해당 API는 기존 `X-Service-Key` 인증과 이벤트 키 중복 방지를 사용합니다. SSE `GET /api/hub/plate-events/stream`은 새로운 인식 이벤트의 저장이 커밋되면 권한 범위 내 관리자에게 갱신 신호를 전송합니다. Vue는 기존 이벤트 조회 API에서 실제 결과를 읽으며 연결 단절 시 조회로 복구합니다. 수동 인식은 `POST /api/hub/cameras/{cameraId}/plate-recognitions`를 사용합니다.

거점소독시설에서 인식 실패 또는 번호판 없는 저신뢰 인식이 발생하면 `plate_recognition`만 저장합니다. 내부 인식 수신 응답의 `entryId`는 null이며 차단기 명령은 `HOLD`입니다. 관리자 번호판 입력(`POST /api/hub/visits`, 기존 `recognitionId` 지정) 시 해당 인식과 연결된 `vehicle_entry`를 생성합니다. 차단기 결과는 출입 기록 생성 후 전송할 수 있습니다.

Flyway V20은 `plate_recognition`에 `detection_confidence`와 `ocr_confidence` 컬럼을 추가합니다.
Flyway V21은 `plate_recognition.confidence`를 제거하고 `judgment_policy`의 신뢰도 기준을 탐지와 OCR로 분리합니다.
자동·수동 인식 성공은 탐지 신뢰도 0.50 이상, OCR 신뢰도 0.80 이상을 초기 기준으로 사용합니다.
기존 정책의 `min_confidence` 값은 OCR 기준으로 이전되며, 기존 인식의 결과 및 이미 수집한 개별 신뢰도는 유지합니다.
개별 신뢰도를 기록하기 전의 인식 건은 해당 값이 NULL입니다. 삭제 전 종합 신뢰도가 필요하면 마이그레이션 전 DB를 백업합니다.
이벤트 조회와 인식 상세 API는 `detectionConfidence`, `ocrConfidence`로 각각 반환합니다.
기존 기록 및 신뢰도가 없는 결과의 새 컬럼은 NULL입니다.
V20 적용 후 새 AI 백엔드를 실행하면 두 신뢰도 값을 수신할 수 있습니다.

차량 GPS 조회는 출처(`MOCK`, `DEVICE`)와 관계없이 `gps_track`의 모든 측정 기록을 조회합니다. 차량 등록에는 현행 즉시 등록 정책을 적용하고, 새 화면에서 제출한 소유 구분과 개인정보 동의를 별도로 보존합니다.

이동 경로 API는 조회 기간의 좌표와 시설 출입 이력을 조회합니다.
Flyway V12는 GPS 기록의 `position_address`, `route_type` 컬럼과 해당 값만 삭제합니다. 기존 환경을 갱신할 때는 DB 백업 후 백엔드를 재시작하고 프론트엔드를 함께 갱신합니다. 삭제된 컬럼까지 복구해야 하면 마이그레이션 전 백업이 필요합니다.

### GPS 측정 기록 수집 API

백엔드 `.env`에 `GPS_API_KEY`를 설정하고 GPS 장비에도 같은 값을 설정합니다. 키는 무작위로 생성하며 `FIELD_SERVICE_KEY`와 달라야 합니다.
`POST /internal/gps-tracks`에 `X-GPS-API-Key` 헤더와 다음 JSON을 전송합니다. 차량 ID와 측정 시각은 실제 요청에 맞춥니다. 좌표는 WGS84 십진수입니다.

```json
{
  "vehicleId": 1,
  "latitude": 35.123456,
  "longitude": 128.123456,
  "recordedAt": "2026-12-17T12:00:00+09:00",
  "speedKmh": 54.5
}
```

활성 차량의 유효한 측정 기록을 `gps_track`에 저장하고 HTTP 201과 기록 ID, 좌표, 측정·수신 시각, 속도, 출처를 반환합니다. 서버에서 `received_at`과 `source=DEVICE`를 설정합니다. `speedKmh`는 km/h 단위의 선택값으로, 측정되지 않았다면 `speed_kmh`는 NULL로 저장합니다. 위도·경도 범위를 검증하고 좌표는 소수점 6자리, 속도는 소수점 2자리로 저장합니다. 과거에 측정한 기록도 수신하며 동일한 차량·시각·좌표를 재전송하면 기존 기록을 반환합니다. 기존 속도가 NULL인 경우 재전송한 속도로 보완하고, 이미 저장된 속도와 다른 값이 전달되면 HTTP 409를 반환합니다.

실제 장비 연결 시 송신 서비스는 개인정보 및 위치정보 수집에 동의한 차량의 기록을 전송해야 합니다. 현재 백엔드의 차량 등록 정보에는 위치정보 수집 동의를 별도로 관리하는 항목이 없습니다.

모의 본인인증은 기본으로 비활성화됩니다. 개발 또는 테스트에서 모의 동작이 필요한 경우 해당 옵션을 켭니다. 관리자 비밀번호 찾기는 운전자와 동일한 포트원 V2 · KG이니시스 통합인증을 사용합니다. 새 인증 요청 테이블은 V14 마이그레이션으로 생성됩니다. V16은 기존 SMS 인증 요청 테이블과 인증번호 이력을 삭제합니다. 삭제된 이력 복구에는 마이그레이션 전 백업이 필요합니다.

## 축산관계시설 출입 통제

### 관리자 등록과 로그인

역할 `LIVESTOCK_ADMIN`은 축산관계시설(`LIVESTOCK_FACILITY`) 한 곳을 담당하는 관리자입니다. 아이디와 비밀번호 없이 본인인증으로만 로그인합니다.

- 통합관리자가 이름, 휴대전화 번호(`010` + 숫자 8자리), 담당 시설을 먼저 등록합니다. 같은 번호는 두 번 등록할 수 없습니다.
- 등록되지 않은 번호는 본인인증을 해도 403, 사용 중지한 계정은 로그인이 거부됩니다. 로그인하면 계정 이름은 본인인증 성명으로 갱신됩니다.
- 담당 시설을 바꾸거나 사용을 중지하면 해당 계정의 리프레시 토큰을 폐기합니다.

### 도착 판정

Flyway V34는 기존 인식 실패의 탐지 분류를 해제하고 통합관리자 알림을 숨깁니다. 원본 인식·출입·조치 이력은 유지하며 축산관계시설의 기존 수동 거절은 결정 시각으로 집계합니다. 적용 전 DB 백업을 보관하고 백엔드와 프론트엔드를 함께 갱신합니다. 이전 탐지 상태까지 복원하려면 적용 전 백업이 필요합니다.

카메라가 축산관계시설에서 차량을 인식하면 판정하고 알림을 보냅니다. 차단기는 사유와 관계없이 `HOLD`이며, 시설 관리자가 승인하면 `OPEN`이 됩니다.

| 도착 시 판정 사유 | 차단기 | 시설 알림 | 통합관리자 알림 | 승인·거절 |
| --- | --- | --- | --- | --- |
| `DISINFECT_OK`, `REDISINFECT_OK`(필증 유효) | HOLD, 승인하면 OPEN | 발송 | 없음 | 가능 |
| `EXPIRED`(필증 만료) | HOLD | 발송 | 없음 | 불가 |
| `CERTIFICATE_USED`(필증 사용 완료) | HOLD | 발송 | 없음 | 불가 |
| `NO_RECORD`(필증 기록 없음) | HOLD | 발송 | 발송 | 불가 |
| `UNREGISTERED`(미등록) | HOLD | 발송 | 발송 | 불가 |
| `NO_REDISINFECT_AFTER_RISK`(재소독 안 함) | HOLD | 발송 | 발송 | 불가 |
| `RECOGNITION_FAIL`(인식 실패·저신뢰) | HOLD | 발송 | 없음 | 불가 |

승인은 `ENTERED`, 거절은 `NOT_ENTERED`로 기록합니다. 거절 사유는 필수이고 최대 255자입니다. 도착 후 필증이 만료되면 승인할 수 없고 거절은 할 수 있습니다.

- 담당 시설 ID가 필증의 `destinationFacilityId`와 일치하고 유효한 미사용 필증일 때만 승인합니다. 도착 목록에서 `canDecide`는 판정 가능 여부, `canApprove`는 승인 가능 여부입니다. 차단 사유는 `approvalBlockedReason`에 표시됩니다. 목적지가 담당 시설과 다르거나 필증이 이미 사용됐다면 승인과 거절 모두 처리할 수 없습니다.
- 승인과 같은 트랜잭션에서 `disinfection.used_at`을 기록합니다. 필증 상태는 `USED`(사용 완료), `VALID`(유효), `EXPIRED`(만료)입니다. 거절하면 필증을 사용 처리하지 않습니다. 거절 시각에 `ENTRY_REJECTED`(진입 거절 차량) 탐지와 통합관리자 알림을 한 번 등록합니다.
- `GET /api/hub/disinfection-certificates/destinations`는 운영 중인 축산관계시설의 ID·시설명·지역·주소를 반환합니다. `POST /api/hub/visits/{visitId}/disinfection-completion`에 숫자 `destinationFacilityId`를 전달합니다. 생략하면 방문 당시 운행 계획의 목적지를 사용하며, 두 값이 모두 없거나 비활성·타 유형 시설이면 발급할 수 없습니다. 운행 계획과 필증의 `routeTo`는 조회 시 연결한 현재 시설명입니다.

### V30 목적지 이전 및 복구

배포 전 쓰기를 중지하고 DB를 백업합니다. V30은 기존 목적지명의 앞뒤 공백을 제거한 뒤 축산관계시설 한 곳과만 일치하면 ID를 연결합니다. 동명·누락·미일치 건은 ID를 비워 승인을 차단합니다. 배포 전 미확인 건을 대조하고 적용 후 기존 승인 필증에 최초 승인 시각이 기록됐는지 확인합니다. 기존 목적지 이름 열을 삭제하므로 복구 시에는 배포 직전 백업과 이전 서버 버전을 함께 복원합니다.

같은 결정을 다시 요청하면 저장된 결과를 반환하고, 다른 결정은 409입니다.

### API

| 권한 | 요청 |
| --- | --- |
| 공개 | `POST /api/auth/livestock/identity/requests` |
| 공개 | `POST /api/auth/browser/{tabId}/livestock-verify` `{authRequestId}` |
| 통합관리자 | `GET·POST /api/admin/livestock-managers`, `POST` 본문 `{userName, phone, facilityId}` |
| 통합관리자 | `PATCH /api/admin/livestock-managers/{userId}` `{facilityId, active}` |
| 통합관리자 | `GET /api/admin/livestock-managers/facilities` |
| 축산관계시설 관리자 | `GET /api/livestock/visits?page&size` |
| 축산관계시설 관리자 | `GET /api/livestock/certificates/{certificateId}` |
| 축산관계시설 관리자 | `PATCH /api/livestock/visits/{visitId}/entry-decision` `{decision, reason}` |
| 운전자 | `GET /api/me/travel-facilities` |

`POST /api/me/vehicles/{vehicleId}/travel-plan`의 본문은 `{originFacilityId, destinationFacilityId}`입니다. 출발지는 운영 중인 거점소독시설, 도착지는 운영 중인 축산관계시설이어야 합니다. 거점 인식으로 자동 시작되는 운행은 시설 선택이 필요 없습니다.

V35는 운행 사전 경로 미선택 여부를 `started_without_route`에 저장합니다. 필증 발급 트랜잭션에서 같은 방문의 운행에 거점 출발지와 필증 도착지 ID를 채웁니다. 기존 출발지·도착지는 먼저 선택한 값을 유지합니다. 이전 발급 건은 운행의 출발 방문과 필증이 직접 연결된 경우에만 빈 경로를 복원합니다. 배포 전 DB를 백업하고 백엔드를 먼저 기동한 뒤 프론트엔드를 배포합니다. 기존 값까지 복원하려면 배포 전 백업을 사용합니다.

운행 목록과 현재 운행의 `canSelectDestination`은 운행 중인 차량이 필증의 목적지에서 진입 승인을 받고 필증 사용이 완료되면 참입니다. 단순 도착·승인 대기·거절·유효시간 경과만으로는 선택할 수 없습니다. 승인 커밋 후 기존 운행 변경 스트림으로 운전자에게 갱신을 알립니다.

`POST /api/me/vehicles/{vehicleId}/travel-plan/{planId}/next`에 `{destinationFacilityId}`를 전송합니다. 본인 차량과 승인 이력을 확인하고 이전 운행 종료와 다음 운행 시작을 한 트랜잭션으로 처리합니다. 출발지는 승인한 시설입니다. 이미 종료된 운행에 다시 요청하면 409를 반환합니다. 다음 시설의 진입에는 새 소독필증이 필요합니다. 선택한 목적지에서 진입을 승인받기 전에 거점 인식으로 새 구간이 시작되면 목적지 ID를 이어받습니다. V32는 기존에 이 과정에서 목적지가 빈 자동 운행도 복원합니다.


Flyway V33은 필증 발급 시점의 시설 주소를 저장할 수 있도록 `disinfection.facility_address`를 추가합니다. 백엔드를 먼저 기동한 뒤 프론트엔드를 갱신합니다. 기존 필증은 이전 표시를 유지합니다. 이전 앱으로 복구할 때는 추가한 열을 유지하면 새 필증의 주소도 보존됩니다.

Flyway V29는 `LIVESTOCK_ADMIN` 역할과 `livestock_identity_request` 테이블을 추가하고, 도착 위반 유형(`UNREGISTERED`, `RECOGNITION_FAIL` 포함)과 승인·거절 기록을 허용하도록 `vehicle_entry` 제약을 바꿉니다. 백엔드를 재시작하면 적용되며 프론트엔드를 함께 갱신합니다.

## 로컬 테스트 데이터

Flyway 마이그레이션이 적용된 로컬 DB에서 [시드 SQL](scripts/seed-local.sql)을 실행합니다. 시드 관리자에 사용할 비밀번호를 Spring Security의 BCrypt로 해시한 뒤 `BIONEX_SEED_PASSWORD_HASH` 환경변수에 넣습니다.

```powershell
psql -X -h localhost -U 로컬_DB_사용자 -d mseok -f scripts/seed-local.sql
```

기본 데이터에는 통합관리자 `seed.control`, 거점관리자 `seed.hub01`~`seed.hub12`, 차량 2,400대와 출입·소독·GPS·알림·설비 이력이 들어 있습니다. 포트원 키를 비운 모의 본인인증 환경에서는 합성 전화번호 `01000000000`으로 첫 번째 테스트 운전자의 차량을 조회할 수 있습니다. 데이터 날짜는 처음 실행한 시각을 기준으로 생성되며, 같은 DB에서 다시 실행하면 기존 시드가 유지됩니다.

시드에는 `[시드] 축산시설 25`를 담당하는 축산관계시설 관리자 1명(`01000009201`)도 들어 있습니다. 모의 본인인증 환경의 축산관계시설 로그인은 이 번호를 사용합니다.
이 계정이 추가되기 전에 시드를 적용한 DB는 다시 실행해도 계정이 생기지 않습니다. 통합관리자 화면에서 이 번호를 등록하거나 새 DB에 시드를 적용합니다.

차량 이동 경로 조회 화면을 확인하려면 기본 시드 적용 후 [도로 경로 시드](scripts/seed-gps-routes.sql)를 실행합니다.

```powershell
psql -X -h localhost -U 로컬_DB_사용자 -d mseok -f scripts/seed-gps-routes.sql
```

차량번호 검색에 `가상경로`를 입력하면 대구 달성군의 `가상경로01`~`가상경로03`을 찾을 수 있습니다.
날짜는 실행일(KST)을 기준으로 잡으며, 같은 날 다시 실행해도 경로와 출입 이벤트가 중복되지 않습니다.
`01`과 `03`은 소독필증이 연결된 이행 완료 사례이고 `02`는 소독 기록 미확인 사례입니다.

## 방역시설 공공데이터 갱신

농림축산식품 공공데이터 포털에서 [거점소독시설](https://data.mafra.go.kr/opendata/data/indexOpenDataDetail.do?data_id=20220622000000002114)과
[통제초소](https://data.mafra.go.kr/opendata/data/indexOpenDataDetail.do?data_id=20220622000000002115) API 이용을 신청하고,
발급한 인증키를 백엔드 `.env`의 `MAFRA_OPEN_DATA_API_KEY`에 저장합니다. 실행할 백엔드의 IP를 이용 신청에 등록합니다.

통합관리자 화면에서 해당 시설의 **새로고침**을 누르면 선택한 종류의 공공데이터를 DB에 저장합니다.
전체 목록을 수신한 경우에만 표와 지도를 교체하고 마지막 성공 시각을 표시합니다.
출입·소독 기록이나 계정에서 쓰는 시설 ID는 보존하며, 이전 시드 시설은 시설 현황에서 숨깁니다.
공공데이터는 운영시간을 제공하며 실시간 운영 상태 집계에서는 제외됩니다.
