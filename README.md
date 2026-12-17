# 백엔드

## 로컬 실행

Java 21과 PostgreSQL을 사용합니다. `.env.example`을 `.env`로 복사해 DB 접속 정보와 `JWT_SECRET`을 채운 뒤 실행합니다. 애플리케이션은 작업 디렉터리의 `.env`를 읽고, 같은 이름의 OS 환경변수가 있으면 환경변수를 우선합니다. `.env`는 Git에 올리지 않습니다.

| 변수 | 설명 |
| --- | --- |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | PostgreSQL 접속 정보 |
| `JWT_SECRET` | Base64로 인코딩한 32바이트 이상의 서명 키 |
| `JWT_ACCESS_TOKEN_EXPIRATION`, `JWT_REFRESH_TOKEN_EXPIRATION` | 토큰 만료 시간(기본 `30m`, `14d`) |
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

GPS 조회는 MOCK 데이터만 사용합니다. 장비를 통한 실제 위치 수집은 별도 연동이 필요합니다. 차량 등록에는 현행 즉시 등록 정책을 적용하고, 새 화면에서 제출한 소유 구분과 개인정보 동의를 별도로 보존합니다.

모의 본인인증과 SMS 발송은 기본으로 비활성화됩니다. 개발 또는 테스트에서 모의 동작이 필요한 경우 해당 옵션을 켭니다. 실제 SMS 문자 발송기는 별도로 구성해야 합니다.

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
