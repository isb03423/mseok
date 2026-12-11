# 백엔드

## 로컬 실행

Java 21과 PostgreSQL을 사용합니다. `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`에 개발 DB 접속 정보를 지정한 뒤 실행합니다.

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
