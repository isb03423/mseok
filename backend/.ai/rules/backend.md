# 백엔드 코딩 규칙

독립 개발 브랜치의 루트 또는 통합 저장소의 `backend/`에서 작업한다. `build.gradle`에 설정된 Java 도구 체인으로 Gradle Wrapper를 사용한다. Windows에서는 `./gradlew.bat test`와 `./gradlew.bat build`, macOS·Linux에서는 `./gradlew test`와 `./gradlew build`가 진입점이다. Flyway는 `src/main/resources/db/migration/`의 SQL을 적용하며, 통합 테스트는 Docker의 임시 PostgreSQL을 사용한다. 실행에 필요한 환경은 `README.md`를 참고한다.

[Notion 코딩 규칙](https://app.notion.com/p/431aa546994681e99ea1e71b26089190?pvs=204)

### BE-01 계층, 명명, 오류 응답 · 권장 후보

HTTP 계층은 입력을 검증하고 요청·응답을 변환한다. 서비스 계층은 업무 규칙과 트랜잭션을 관리하고, 데이터 접근 계층은 조회·저장을 맡는다. Java 명명은 클래스·인터페이스에 UpperCamelCase, 메서드·변수에 lowerCamelCase를 적용하는 안으로 검토하며 공개 최상위 타입의 파일명은 타입명과 맞춘다. 오류는 공통 응답 형식과 안정적인 오류 코드로 반환한다.

**확인** — 업무 규칙의 위치와 오류 응답 일관성을 리뷰한다. 명명·import 규칙은 실제 저장소의 IDE 및 검사 설정과 대조한다.

### BE-02 역할과 관할·시설 범위 · 필수 후보

이력·차량·시설 조회와 상태 변경 API에서 역할과 데이터 범위를 서버가 확인한다. 목록 조회뿐 아니라 개별 상세, 파일 조회, 수정 요청에도 같은 범위를 적용한다.

**스킬 활용 (권장)** — 시설 및 사용자 권한 검증용 데이터가 필요한 경우 `database-seeding`으로 합성 데이터를 구성하여 정상 조회와 타 시설 조회 거절을 검증한다.

**확인** — 같은 역할의 사용자가 다른 시설이나 권한 범위 밖의 리소스를 직접 요청했을 때 데이터가 반환되지 않는지 테스트한다. 요구사항 정의서의 관할 범위·담당 시설 접근 기준을 반영했다.

### BE-03 소독 이력 저장과 소독필증 발급 · 필수 후보

소독 이력 저장과 소독필증 발급·저장은 하나의 트랜잭션으로 처리한다. 중간 실패 시 완료 처리를 취소한다. 재처리와 동시 요청에서 같은 소독 건의 중복 발급을 방지한다. 동일 건을 식별하는 키와 충돌 시 응답은 저장소와 API 계약에서 정의한다.

**스킬 활용 (권장)** — 소독 이력 및 소독필증 발급 테스트 데이터를 만들 때 `database-seeding`을 활용하여 정상·중복·실패 시나리오를 재현한다.

**확인** — 성공, 발급 단계 실패, 동일 건 재요청, 동일 건 동시 요청을 검증한다. 근거는 FR-007이다.

### BE-04 출입 이벤트와 진입 판단 · 필수 후보

장비가 전달하는 이벤트의 식별 기준을 정하고, 재전송된 이벤트의 저장과 처리 방식을 정의한다. 진입 판단은 승인된 방역 기준과 확인한 이력을 사용한다. 인식 실패, 조회 실패, 검증 자료 부족 시의 판단은 각각 팀이 확정한 정책을 구현한다.

**확인** — 정상 이벤트, 재전송, 소독 이력 미확인, AI 응답 실패를 따로 검증한다. 긴급 수동 처리와 차단기 제어 규칙은 장비 연동 계약 및 팀 결정에 따른다.

### BE-05 DB 변경과 외부 연동 · 필수 후보

스키마 변경 시 기존 데이터가 있는 환경의 적용 순서와 복구 경로를 기록한다. 외부 연동에는 타임아웃과 실패 처리를 정의하고, 재시도 여부는 중복 처리의 영향과 상대 시스템의 계약에 맞춘다. 조회 기간과 검색 입력을 검증하고, 목록은 팀이 채택한 페이지네이션 규약을 적용한다.

**스킬 활용 (권장)** — 개발 DB나 장비 이벤트 테스트 데이터를 보강할 때 `database-seeding`을 활용한다. 반복 실행 시 중복 여부와 데이터 정합성을 확인한다.

**확인** — 개발용 DB에서 기존 데이터로 변경 적용을 검증한다. AI·장비 연동의 성공, 타임아웃, 계약과 다른 응답을 처리하는지 확인한다.

### BE-06 개발 환경 및 기술 스택 · 적용 기준

사용자가 지정한 개발 환경과 기술 스택은 아래와 같다. 상세 라이브러리 버전은 Gradle 설정과 일치시킨다.

| 구분 | 적용 기술 |
| --- | --- |
| 언어 | Java 21 |
| 프레임워크 | Spring Boot 4.2.0 |
| DB | PostgreSQL |
| 데이터 접근 | Spring Data JPA |
| DB 마이그레이션 | Flyway |
| 빌드 | Gradle |
| 인증·인가 | JWT, Spring Security |
| DTO | Java Record |
| 객체 매핑 | MapStruct |
| 코드 간소화 | Lombok |
| API 문서 | Swagger(OpenAPI) |
| 포맷터 | Eclipse JDT Formatter |
| 자동 포맷팅 | Spotless |
| 규칙 검사 | Checkstyle |
| 편집 환경 | EditorConfig |

별도 파일 저장 기능은 적용 범위에서 제외한다. 백엔드 Git 저장소 주소는 코딩 규칙에 포함하지 않는다. PostgreSQL 세부 버전은 별도 검토 사항을 참조한다. DB 마이그레이션 도구는 Flyway로 확정한다.

**확인** — 실제 Gradle 의존성, Java Toolchain 및 개발 환경에서 지정된 버전과 빌드 호환성을 확인한다.

### BE-07 코드 스타일 및 명명 · 적용 기준

Naver Java Convention을 기반으로 프로젝트 자체 규칙을 적용한다. Palantir의 Stream, Lambda, Builder 작성 방식은 가독성 참고용으로만 사용하며 Palantir Java Format 자체는 적용하지 않는다.

| 항목 | 기준 |
| --- | --- |
| 들여쓰기 | 공백 4칸 (Space), Tab 사용 금지 |
| 줄바꿈 들여쓰기 | 공백 8칸 (Space) |
| 최대 줄 길이 | 120자 기준 |
| 인코딩 및 개행 | UTF-8 / LF |
| 중괄호 | K&R 스타일, 조건문 한 줄도 생략하지 않음 (권장) |
| import | Naver 기준 정렬, 와일드카드 금지, 미사용 import 제거 (권장) |
| 파일 끝 및 공백 | 마지막 개행 필수, 후행 공백 제거 (권장) |
| 가독성 | 과도한 중첩·복잡한 Stream/Lambda 지양, Early Return 활용 |

| 구분 | 명명 방식 | 예시 |
| --- | --- | --- |
| 패키지 | 소문자 | disinfection |
| 클래스·인터페이스 | PascalCase | VehicleService |
| 메서드·변수 | camelCase | registerVehicle, vehicleNumber |
| 상수·Enum 값 | UPPER\_SNAKE\_CASE | MAX\_RETRY\_COUNT, APPROVED |
| 요청 DTO | 기능명 + Request | VehicleCreateRequest |
| 응답 DTO | 기능명 + Response | VehicleDetailResponse |
| Mapper | 도메인명 + Mapper | VehicleMapper |
| 예외 | 예외명 + Exception | VehicleNotFoundException |

공개 최상위 타입은 파일명과 타입명을 일치시킨다. 불필요한 추상화와 미사용 코드를 지양하고, 메서드는 명확한 책임을 갖도록 작성한다. 주석은 코드 동작의 반복 설명보다 작성 이유·제약을 설명한다. 복잡한 공통 API에는 Javadoc을 권장하며, 주석 처리된 미사용 코드는 제거한다.

주석과 Javadoc 본문의 줄바꿈은 공통 규칙 COM-06을 따른다.

**enum 상수 배치**

enum 상수는 각각 새 줄에서 시작한다. 상수 이름과 생성자 인수는 120자 이내에서 한 줄로 작성한다. 줄 길이를 넘으면 해당 상수의 인수 목록에서 줄을 나눈다.

```java
    INVALID_INPUT(HttpStatus.BAD_REQUEST, "입력값이 올바르지 않습니다."),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "인증이 필요합니다."),
    INVALID_TOKEN(HttpStatus.UNAUTHORIZED, "유효하지 않거나 만료된 토큰입니다."),
    ACCESS_DENIED(HttpStatus.FORBIDDEN, "접근 권한이 없습니다."),
    INTERNAL_SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 내부 오류가 발생했습니다.");
```

Eclipse JDT Formatter는 공백 들여쓰기 4칸 및 연속 줄 들여쓰기 8칸으로 설정한다. Spotless, Checkstyle 및 EditorConfig도 같은 기준으로 맞춘다.

**확인** — 포맷터·Checkstyle 설정과 변경 코드 검토에서 명명, 들여쓰기, 코드 가독성, 책임 분리를 검사한다.

### BE-08 도메인별 패키지 및 계층 분리 · 적용 기준

도메인 중심으로 구성하며 각 도메인의 내부에서 계층을 분리한다. 아래 구조는 예시이며 실제 필요에 따라 패키지를 생성한다.

```txt
com.project
├── global
│   ├── config
│   ├── security
│   ├── exception
│   ├── response
│   └── entity
└── domain
    ├── vehicle
    │   ├── controller
    │   ├── service
    │   ├── repository
    │   ├── entity
    │   ├── dto
    │   ├── mapper
    │   └── enums
    ├── member
    ├── facility
    ├── disinfection
    ├── access
    └── monitoring
```

| 계층 | 책임 |
| --- | --- |
| Controller | HTTP 요청 수신, 입력 검증, 응답 변환 |
| Service | 업무 로직, 트랜잭션 |
| Repository | 데이터 조회·저장 |
| Entity | 영속 데이터와 도메인 상태 관리 |
| DTO | API 및 계층 간 데이터 전달 |
| Mapper | 객체 변환 |

Controller → Service → Repository의 기본 의존 흐름을 따른다. Controller의 Repository 직접 호출, Repository의 업무 로직, Service의 HTTP 요청·응답 객체 직접 의존, 순환 참조를 지양한다. 생성자 주입을 사용하고 필드 주입을 지양한다. Service 인터페이스는 실제 추상화 필요성이 있는 경우 작성하는 것을 권장한다.

**확인** — 계층별 책임, 의존 방향, 공통 모듈의 재사용 여부를 리뷰한다.

### BE-09 DTO 및 Entity 작성 · 적용 기준

DTO는 Java Record를 사용하며 요청과 응답을 분리한다. Entity는 API 요청·응답에 직접 노출하지 않고, 클라이언트에 필요한 필드만 응답한다. Entity는 API 요청 DTO에 의존하지 않도록 한다.

```java
public record VehicleCreateRequest(
        String vehicleNumber,
        Long facilityId
) {
}
```

Entity의 클래스 단위 @Setter 및 @Data를 금지하고, JPA 기본 생성자는 protected를 권장한다. 상태 변경은 목적이 명확한 메서드로 처리한다.

```java
@Getter
@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Vehicle {

    @Id
    private Long id;

    private String vehicleNumber;

    public void changeVehicleNumber(String vehicleNumber) {
        this.vehicleNumber = vehicleNumber;
    }
}
```

**확인** — Entity 직접 반환, 무분별한 Setter, 개인정보 과다 노출 여부를 확인한다.

### BE-10 MapStruct 및 Lombok · 적용 기준

| 구분 | 적용 방식 |
| --- | --- |
| MapStruct | Spring Bean으로 등록 (componentModel = "spring") |
| 공통 설정 | @MapperConfig 권장 |
| 미매핑 필드 | ReportingPolicy.ERROR 권장, 의도적 제외는 명시 |
| Lombok 연동 | lombok-mapstruct-binding Annotation Processor 적용 |
| Mapper 책임 | 객체 변환만 담당하며 업무 로직·상태 변경은 Entity/Service에서 처리 |
| Lombok 허용 | @Getter, @RequiredArgsConstructor, @NoArgsConstructor, @Slf4j |
| 제한적 사용 | @Setter, @Builder, @ToString, @EqualsAndHashCode |
| 금지 | Entity의 @Data 및 클래스 단위 @Setter |

```java
@Mapper(componentModel = "spring")
public interface VehicleMapper {

    VehicleResponse toResponse(Vehicle vehicle);
}
```

Entity의 Builder, 동등성, ToString은 식별자·연관관계·민감정보 및 지연 로딩을 고려한다. MapStruct가 Entity의 상태 변경 규칙을 우회하지 않도록 한다.

**확인** — Gradle 컴파일 시 매핑 누락과 Annotation Processor 충돌 여부를 확인한다.

### BE-11 REST API 설계 · 적용 기준

| 항목 | 기준 |
| --- | --- |
| 접두사 | /api |
| 리소스 | 소문자 복수형 명사 우선 |
| 단어 구분 | 하이픈 |
| 식별 | Path Variable |
| 검색·필터 | Query Parameter |
| JSON 필드 | camelCase |

| 기능 | Method | URL 예시 |
| --- | --- | --- |
| 목록 | GET | /api/vehicles |
| 상세 | GET | /api/vehicles/\{id\} |
| 등록 | POST | /api/vehicles |
| 전체 수정 | PUT | /api/vehicles/\{id\} |
| 부분 수정 | PATCH | /api/vehicles/\{id\} |
| 삭제 | DELETE | /api/vehicles/\{id\} |

CRUD로 표현하기 어려운 업무는 의미가 명확한 별도 API를 정의한다. 실제 실패를 HTTP 200으로 반환하지 않는다.

| HTTP 상태 | 기준 |
| --- | --- |
| 200 / 201 / 204 | 정상 처리 / 생성 / 본문 없는 성공 |
| 400 / 401 / 403 | 요청 오류 / 인증 실패 / 권한 부족 |
| 404 / 409 / 429 | 대상 없음 / 상태 충돌·중복 / 요청 제한 초과 |
| 500 / 502 / 503 / 504 | 내부 오류 / 연동 응답 오류 / 서비스 이용 불가 / 게이트웨이 응답 지연 |

502·504는 서버가 게이트웨이 역할을 하는 상황에 맞게 사용한다.

**확인** — HTTP Method, URL, 상태 코드 및 API 명세가 일치하는지 검증한다.

### BE-12 공통 응답 및 예외 처리 · 적용 기준

성공 응답은 공통 응답 객체를 사용한다. 아래 code, message, data 구조는 검토된 권장 규격이다.

```json
{
  "code": "SUCCESS",
  "message": "정상적으로 처리되었습니다.",
  "data": { "vehicleId": 1 }
}
```

오류 응답은 RFC 9457 기반 ProblemDetail을 사용하고 사용자 정의 업무 오류 코드(code)를 확장한다. 성공 응답으로 감싸지 않는다.

```json
{
  "type": "about:blank",
  "title": "Conflict",
  "status": 409,
  "detail": "이미 등록된 차량입니다.",
  "instance": "/api/vehicles",
  "code": "VEHICLE_ALREADY_EXISTS"
}
```

| 구분 | 기준 |
| --- | --- |
| 정상 Content-Type | application/json |
| 오류 Content-Type | application/problem+json |
| HTTP 204 | 응답 본문 없음 |
| 업무 오류 코드 | UPPER\_SNAKE\_CASE, 공통 Enum 또는 오류 코드 객체 |
| 입력 오류 | 필요한 경우 errors 확장 필드로 필드별 정보 제공 |
| 전역 예외 | @RestControllerAdvice |
| 인증 예외 | AuthenticationEntryPoint |
| 인가 예외 | AccessDeniedHandler |

type은 오류 유형 URI, title은 유형 제목, status는 HTTP 상태, detail은 발생한 오류 설명, instance는 개별 발생 건을 식별하는 URI를 의미한다. instance의 정확한 식별 규약은 API 계약에서 통일한다. SQL 오류, Stack Trace, 내부 환경정보를 클라이언트에 노출하지 않는다. FE-06\~08 알림 규칙과 연계할 수 있도록 안정적인 코드와 사용자용 메시지를 제공한다.

**확인** — 정상·검증 실패·인증 실패·인가 실패·업무 충돌·내부 오류의 HTTP 상태와 응답 스키마를 검증한다.

### BE-13 입력값 검증 · 필수 후보

| 검증 대상 | 방식 |
| --- | --- |
| 필수값 | @NotNull, @NotBlank |
| 길이 | @Size |
| 형식 | @Pattern, @Email |
| 숫자 범위 | @Min, @Max |
| DTO | @Valid |
| 업무 유효성 | Service 또는 도메인 |
| 중복 | Service 검증 및 DB 제약조건 |

프론트엔드 검증과 관계없이 서버에서 재검증한다. 상태 변경, 리소스 존재 여부, 관할 범위 등을 신뢰 경계에서 확인한다.

**확인** — 필수값 누락, 잘못된 형식, 범위 초과, 중복 및 업무상 불허 입력을 테스트한다.

### BE-14 데이터베이스 및 JPA · 필수 후보

| 항목 | 기준 |
| --- | --- |
| 기본키 자료형 | Long |
| 생성 전략 | IDENTITY (검토된 권장안) |
| DB 명명 | snake\_case, 테이블 복수형 권장 |
| 공통 Entity | BaseEntity 권장, 공통 필드가 필요한 엔티티에 적용 |
| 연관관계 | LAZY 우선 |
| Enum 저장 | EnumType.STRING |
| OSIV | 비활성화 권장 |
| 삭제 | 테이블별 Hard Delete / Soft Delete 구분 |
| 운영 스키마 | ddl-auto=update 금지 |

Spring Data JPA 기본 기능을 우선 사용한다. 복잡한 조회에는 JPQL, DTO Projection, Specification 등을 필요에 따라 사용하고 Native Query는 필요한 경우에 제한한다. N+1과 반복문 안 불필요한 쿼리를 방지하며, 대량 조회에는 페이지네이션 또는 배치를 적용한다. 인덱스는 조회 조건과 실행 계획을 기준으로 설계한다. DB의 UNIQUE, FK, NOT NULL 등 제약조건으로 정합성을 보완한다.

스키마 변경 시 기존 데이터 영향, 적용 순서와 복구 방법을 기록한다. DB 마이그레이션은 Flyway를 사용한다. 실제 의존성 및 마이그레이션 설정은 프로젝트 구성 시 검증한다.

**확인** — 쿼리 수, 실행 계획, 제약조건 위반, 기존 데이터가 있는 환경의 스키마 변경을 검증한다.

### BE-15 트랜잭션 및 동시성 · 필수 후보

| 구분 | 기준 |
| --- | --- |
| 조회 | @Transactional(readOnly = true) 권장 |
| 등록·수정·삭제 | 업무 단위 @Transactional |
| 경계 | Service 계층에서 관리 |
| 실패 | 예외별 롤백 조건 확인 |
| 외부 호출 | 장시간 DB 트랜잭션 점유 지양 |
| 동시 등록 | DB 고유 제약조건 |
| 동시 수정 | 낙관적 락 또는 비관적 락 검토 |
| 중복 업무·이벤트 | 멱등성, 이벤트 식별자 및 상태 전환 검증 |

프론트엔드 중복 클릭 방지에 의존하지 않는다. 외부 서비스 호출 결과는 DB 롤백만으로 되돌릴 수 없으므로 필요한 경우 보상·재처리 정책을 정의한다. 소독 이력 및 소독필증 DB 저장에는 BE-03을 적용한다.

**스킬 활용 (권장)** — 트랜잭션·동시성·주요 상태 변경 시 `ponytail-review`를 활용하여 데이터 정합성 및 실패 경로를 점검한다.

**확인** — 동시 요청, 중복 이벤트, 중간 실패, 재시도에서 중복 처리나 부분 저장이 발생하는지 확인한다.

### BE-16 인증 및 인가 · 적용 기준

JWT, Spring Security를 사용하며, 서명과 만료 시각 등 토큰의 유효성을 검증한다. 역할과 관할·시설 범위는 BE-02와 함께 서버에서 검증한다.

| 항목 | 기준 |
| --- | --- |
| JWT 구성 | Access + Refresh Token (검토된 권장안) |
| 비밀번호 | BCrypt 단방향 해시 (검토된 권장안) |
| CORS | 허용 Origin을 명시 |
| 토큰 및 비밀값 | 로그·소스 코드에 출력 금지 |
| 인증 실패 | HTTP 401 |
| 인가 실패 | HTTP 403 |

토큰 만료·재발급·폐기 정책과 저장 방식은 인증 설계 시 확정한다. 쿠키 인증 사용 시 CSRF 방어를 검토한다.

**확인** — 변조·만료 토큰, 권한 부족, 타 시설 리소스 직접 접근을 테스트한다.

### BE-17 로그 및 업무 감사 이력 · 필수 후보

SLF4J 기반 로깅을 사용하고 구현체는 Logback을 권장한다. System.out.println()을 사용하지 않는다.

| 레벨 | 용도 |
| --- | --- |
| TRACE | 상세 실행 추적 |
| DEBUG | 개발·디버깅 |
| INFO | 주요 업무 처리·시스템 상태 |
| WARN | 비정상 상황·주의 |
| ERROR | 업무 실패·시스템 오류 |

요청 ID 등 비민감 식별자로 추적 가능하게 하며, 비밀번호, 토큰, 개인정보 및 차량번호 원본의 불필요한 출력을 금지한다. 시스템 로그와 업무 감사 이력을 분리한다.

| 감사 대상 후보 | 기록 정보 |
| --- | --- |
| 차량번호 정정 | 변경 전후 값, 처리자, 시각 |
| 소독필증 발급 | 발급자, 발급 시각 |
| 승인·반려 | 처리자, 결과, 사유 |
| 수동 진입 허용 | 처리자, 허용 사유 |
| 방역 정책 변경 | 변경 전후 정책 |
| 권한 변경 | 대상, 처리자 |

감사 대상과 보존 기간, 열람 권한은 업무 정책에 따라 확정하며 COM-04를 준수한다.

**확인** — 요청 추적, 민감정보 마스킹, 감사 이력 생성 및 열람 권한을 검증한다.

### BE-18 날짜·시간 및 데이터 단위 · 적용 기준

업무 처리 및 표시 기준은 대한민국 표준시(KST, Asia/Seoul)로 통일한다.

| 항목 | 기준 |
| --- | --- |
| 날짜 | LocalDate, yyyy-MM-dd |
| 시간 | LocalTime |
| 날짜·시간 | OffsetDateTime 권장, ISO 8601 (+09:00) |
| PostgreSQL 시각 | TIMESTAMPTZ 권장 |
| 생성·수정 | createdAt, updatedAt |
| 생성·수정 사용자 | createdBy, updatedBy |
| 삭제 시각 | deletedAt (필요 시) |
| 이벤트 발생·수신 | occurredAt, receivedAt |

TIMESTAMPTZ는 시점을 저장하며 원래 오프셋 자체를 보존하지 않는다. 응답 변환 및 DB 세션 타임존에서 KST를 적용한다. 날짜 경계와 장비 이벤트 발생·수신 시각을 구분한다.

| GPS 항목 | 권장 단위 |
| --- | --- |
| 좌표 | WGS84, 십진수 |
| 위도·경도 | latitude, longitude |
| 거리·정확도 | m |
| 속도 | km/h |

단위와 형식은 연동 계약에 명시한다. GPS 수집 주기와 처리 정책은 별도 확정한다.

**확인** — 자정 경계, API 직렬화, DB 저장·조회 시각 및 장비 발생·수신 시각을 비교한다.

### BE-19 상태값 및 설정 관리 · 필수 후보

업무 상태는 Enum으로 관리하고 허용되지 않은 상태 전환을 차단한다. Enum 변경 시 기존 저장 데이터에 대한 영향을 확인한다. 매직 넘버와 반복 문자열은 상수 또는 설정으로 관리하며 변경 가능한 방역 정책은 하드코딩하지 않는다.

| 항목 | 기준 |
| --- | --- |
| 기본 설정 | application.yml 권장 |
| 환경 분리 | Spring Profile |
| 사용자 정의 설정 | @ConfigurationProperties 권장 |
| 민감정보 | COM-04에 따른 .env/환경변수 및 외부 비밀값 관리 |
| 정책값 | 설정 또는 정책 데이터로 관리 |

**확인** — 상태 전환 오류, 운영 비밀값 포함 여부 및 환경별 설정 재현성을 검증한다.

### BE-20 조회 및 페이지네이션 · 적용 기준

| 항목 | 기준 |
| --- | --- |
| 페이지 시작 | 0 |
| 요청 | page, size, sort |
| 기본 크기 | 20 (검토된 권장안) |
| 최대 크기 | 100 (검토된 권장안) |
| 빈 목록 | \[\] |
| 기본 정렬 | 업무별 기준 및 안정적인 보조 정렬 정의 |

검색 조건, 조회 기간, 크기 및 허용 정렬 필드를 검증한다. 무제한 조회를 지양하며 페이지 응답의 메타데이터는 공통 API 명세에 정의한다.

**확인** — 첫 페이지, 빈 목록, 최대 크기 초과, 잘못된 정렬, 중복·누락 없는 페이지 이동을 테스트한다.

### BE-21 API 문서화 · 적용 기준

Swagger(OpenAPI)로 기능, 파라미터, Request/Response Body, 필수값·자료형·허용 범위, 상태 코드·업무 오류 코드, JWT Bearer 인증과 정상·오류 예시를 관리한다. API 변경 시 구현과 명세를 함께 수정한다. 운영 Swagger 접근은 제한한다.

**확인** — 명세와 실제 요청·응답이 일치하는지 검증한다.

### BE-22 테스트 코드 · 적용 기준

주요 업무 로직 테스트 작성을 필수로 한다. JUnit + Mockito, PostgreSQL 기반 Testcontainers 통합 테스트를 검토된 권장안으로 둔다.

| 구분 | 검증 대상 |
| --- | --- |
| 단위 | 업무 로직, 상태 전환 |
| API | 입력 검증, 응답 및 오류 |
| Repository | 데이터 조회·저장 |
| 통합 | 계층 연동, 트랜잭션 |
| 권한 | 인증·관할·시설 범위 |
| 동시성 | 중복 요청, 동시 변경 |
| 회귀 | 기존 오류 재발 |

**스킬 활용 (권장)** — 주요 업무 로직 테스트를 추가하거나 변경할 때 `ponytail-review`로 경계값·실패·회귀 테스트의 누락 여부를 검토한다.

**확인** — 변경된 주요 로직의 정상·실패·경계값 및 관련 회귀 테스트 결과를 확인한다(COM-05).

### BE-23 자동 포맷팅 및 CI 검증 · 적용 기준

| 도구 | 역할 |
| --- | --- |
| EditorConfig | 편집기 공통 환경 |
| Eclipse JDT Formatter | Java 포맷 정의 |
| Spotless | 포맷 적용 및 검사 |
| Checkstyle | 코딩 규칙 검사 |
| Gradle / CI | 빌드, 테스트 및 자동 검증 |

| 작업 | 명령 |
| --- | --- |
| 자동 포맷 | ./gradlew spotlessApply |
| 포맷 검사 | ./gradlew spotlessCheck |
| 규칙 검사 | ./gradlew checkstyleMain checkstyleTest |
| 테스트 | ./gradlew test |
| 전체 검증 | ./gradlew clean build |

Windows에서는 gradlew.bat을 사용할 수 있다. Spotless와 Checkstyle의 규칙이 충돌하지 않도록 구성하고, MapStruct 등 자동 생성 코드는 스타일 검사 대상에서 제외한다. Gradle build와 CI에 검사 작업을 연결하며 실패 시 수정 후 재검증한다. 실제 연결 여부는 Gradle 설정에서 확인한다.

**확인** — 새 체크아웃에서 포맷 검사, Checkstyle, 테스트 및 빌드가 실행되고 규칙 위반 시 CI가 실패하는지 확인한다.

### BE-24 프로젝트 특화 처리 · 필수 후보

| 대상 | 처리 기준 |
| --- | --- |
| 차량번호 | OCR·수동 입력에 동일 정규화 및 검증 기준 적용, 정정 후 등록 정보·방역 이력 재확인 |
| 소독 이력·소독필증 | BE-03에 따른 트랜잭션 및 중복 발급 방지 |
| GPS | 좌표 형식·범위 검증, 발생·수신 시각 구분, 지연·중복·비정상 좌표 처리 정책 정의 |
| 방역 정책 | 소독필증 유효기간 등 변경 가능한 기준 하드코딩 금지 |
| AI·장비 연동 | 정상·미검출·저신뢰·타임아웃·연결 장애 구분, 연동별 타임아웃과 제한된 재시도 정의 |
| 출입 이벤트 | BE-04에 따른 중복 방지 및 승인된 진입 판단 기준 적용 |
| 이력 보존 | 삭제·정정·열람·보존 기준을 데이터별로 정의 |

인식·조회 실패를 정상 진입 허용으로 단정하지 않는다. 실제 허용·차단·수동 확인 방식은 확정된 방역 정책을 적용한다.

**확인** — 자동·수동 입력, 번호판 정정, 중복 발급, 장비 재전송, 조회 장애, 저신뢰도 등 업무별 정상·실패 시나리오를 검증한다.


### 백엔드 추가 검토 및 적용 상태

사용자가 검토 체크리스트에서 표시한 17개 항목은 검토된 권장 기준으로 본문에 반영하였다. 검토 표시는 팀 전체의 최종 승인 또는 실제 구현·빌드 검증을 의미하지 않는다. DB 마이그레이션 도구는 Flyway로 확정하였다.

| 항목 | 검토된 권장안 |
| --- | --- |
| PostgreSQL | 18 |
| 마이그레이션 | Flyway (확정) |
| 기본키 | IDENTITY |
| DB 테이블명 | 복수형 |
| 공통 필드 | BaseEntity |
| 동적 조회 | JPQL / Specification 등 |
| OSIV | 비활성화 |
| Service 인터페이스 | 필요 시 |
| JWT | Access + Refresh Token |
| 비밀번호 | BCrypt |
| 로그 | Logback |
| 페이지 크기 | 기본 20 / 최대 100 |
| 날짜·시간 | OffsetDateTime + TIMESTAMPTZ |
| 테스트 | JUnit + Mockito |
| DB 통합 테스트 | Testcontainers |
| 정상 응답 | code, message, data |
| 감사 이력 | 업무별 대상·보존 정책 정의 |

GPS 및 장비 연동 정책과 기타 미확정 사항은 별도 하위 페이지에서 관리한다.

Java 21과 Spring Boot 4.2.0에서 Gradle 빌드, Spotless, Checkstyle 및 PostgreSQL 통합 테스트를 검증했다. CI 실행 환경과 적용 범위는 별도 검토 사항을 따른다.
