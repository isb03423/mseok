# 백엔드

## 로컬 실행

Java 21과 PostgreSQL을 사용합니다. `.env.example`을 `.env`로 복사해 DB 접속 정보와 `JWT_SECRET`을 채운 뒤 실행합니다. 애플리케이션은 작업 디렉터리의 `.env`를 읽고, 같은 이름의 OS 환경변수가 있으면 환경변수를 우선합니다. `.env`는 Git에 올리지 않습니다.

| 변수 | 설명 |
| --- | --- |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | PostgreSQL 접속 정보 |
| `JWT_SECRET` | Base64로 인코딩한 32바이트 이상의 서명 키 |
| `JWT_ACCESS_TOKEN_EXPIRATION`, `JWT_REFRESH_TOKEN_EXPIRATION` | 토큰 만료 시간(기본 `30m`, `14d`) |
| `GPS_API_KEY` | GPS 수집 API 전용 키 |
| `CORS_ALLOWED_ORIGINS` | 허용할 프론트엔드 Origin, 쉼표 구분(기본 `http://localhost:5173`) |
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

판정과 필증 발급에는 판정 시각에 적용되는 `judgment_policy` 행이 필요합니다. 운영 기준값은 팀에서 확정한 후 등록합니다. PostgreSQL 통합 테스트는 별도 컨테이너에 합성 기준값을 생성합니다.

`FIELD_SERVICE_KEY`에 서비스 간 공유 키를 설정합니다. AI 백엔드에도 동일한 키를 설정하고 Java 백엔드의 `FIELD_SERVICE_BASE_URL`에 AI 백엔드 URL을 넣습니다. 내부 API 호출 시 `X-Service-Key` 헤더로 인증합니다. 영상 중계, OCR과 예측 모델의 설정은 AI 백엔드의 README에서 확인할 수 있습니다.

GPS 관제·차량 조회는 출처(`MOCK`, `DEVICE`)와 관계없이 `gps_track`의 모든 측정 기록을 조회합니다. 차량 등록에는 현행 즉시 등록 정책을 적용하고, 새 화면에서 제출한 소유 구분과 개인정보 동의를 별도로 보존합니다.

GPS 상세 API는 최신 측정 기록의 `latitude`, `longitude`를 반환하며, 이동 경로 API는 조회 기간의 좌표와 시설 출입 이력을 조회합니다.
실시간 GPS 관제 화면은 `GET /api/admin/gps/realtime/stream`을 구독합니다. GPS 수집 요청이 커밋되면 서버가 `gps-updated` 이벤트로 차량 ID를 알리고, 화면이 기존 조회 API로 최신 데이터를 가져옵니다. 연결이 끊겼다가 복구되면 현재 상태를 다시 조회합니다. 이벤트는 GPS 요청을 처리한 백엔드 인스턴스의 구독자에게 전달됩니다.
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

## 로컬 테스트 데이터

Flyway 마이그레이션이 적용된 로컬 DB에서 [시드 SQL](scripts/seed-local.sql)을 실행합니다. 시드 관리자에 사용할 비밀번호를 Spring Security의 BCrypt로 해시한 뒤 `BIONEX_SEED_PASSWORD_HASH` 환경변수에 넣습니다.

```powershell
psql -X -h localhost -U 로컬_DB_사용자 -d mseok -f scripts/seed-local.sql
```

기본 데이터에는 통합관리자 `seed.control`, 거점관리자 `seed.hub01`~`seed.hub12`, 차량 2,400대와 출입·소독·GPS·알림·설비 이력이 들어 있습니다. 포트원 키를 비운 모의 본인인증 환경에서는 합성 전화번호 `01000000000`으로 첫 번째 테스트 운전자의 차량을 조회할 수 있습니다. 데이터 날짜는 처음 실행한 시각을 기준으로 생성되며, 같은 DB에서 다시 실행하면 기존 시드가 유지됩니다.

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
