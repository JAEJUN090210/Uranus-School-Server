# Uranus School Server

학교 시간표 서비스 Uranus School의 API 서버입니다.

## 기술 구성

- Java 25, Spring Boot 4.2, Gradle
- PostgreSQL 18
- Spring JDBC, Flyway
- 테스트: JUnit, Testcontainers

## 실행

Docker Desktop을 켠 뒤 실행합니다. PostgreSQL은 `compose.yaml`로 자동 시작되고 서버를 끄면 함께 중지됩니다.
Gradle 실행에는 JDK 17 이상이 필요하며, JDK 25가 없으면 Gradle이 자동으로 내려받습니다.

```powershell
.\gradlew.bat bootRun
```

서버 상태는 <http://localhost:8080/actuator/health>에서 확인합니다.

## 테스트

테스트는 별도의 임시 PostgreSQL 컨테이너를 사용하므로 Docker가 필요합니다.

```powershell
.\gradlew.bat test
```

## 데이터베이스 변경

테이블 변경은 `src/main/resources/db/migration`에 `V1__설명.sql` 형식으로 추가합니다.
이미 적용된 파일은 수정하지 않고 새 버전의 파일을 만듭니다.

`compose.yaml`의 계정은 로컬 개발 전용입니다. 운영 환경의 접속 정보는 저장소에 커밋하지 않습니다.
