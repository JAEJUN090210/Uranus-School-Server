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

## 설정

| 환경 변수 | 설명 |
|---|---|
| `URANUS_OPERATOR_LOGIN_ID`, `URANUS_OPERATOR_PASSWORD` | 첫 운영자 계정. 운영자가 한 명도 없을 때만 사용하며 첫 로그인 때 비밀번호를 바꿔야 합니다. |
| `URANUS_JWT_SECRET` | 액세스 토큰 서명 키(32바이트 이상). 없으면 시작할 때마다 임시 키를 만들므로 운영 환경에서는 반드시 설정합니다. |

## API

| 경로 | 사용자 | 기능 |
|---|---|---|
| `/api/v1/auth` | 모두 | 로그인, 토큰 갱신, 로그아웃, 내 정보, 비밀번호 변경 |
| `/api/v1/operator/schools` | 운영자 | 학교 등록, 학교 관리자 계정 발급·초기화·비활성화 |
| `/api/v1/admin` | 학교 관리자 | 학교 코드 재발급, 교사 계정 발급·초기화·비활성화 |

- 교사와 학교 관리자는 `schoolCode`를 함께 보내 로그인하고, 운영자는 `schoolCode` 없이 로그인합니다.
- 갱신 토큰은 한 번만 쓸 수 있습니다. 이미 쓴 토큰을 다시 보내면 세션이 끝나므로, 앱은 갱신 요청을 동시에 보내지 않아야 합니다.
- 오류 응답의 `code` 값으로 오류 종류를 구분합니다.

## 테스트

테스트는 별도의 임시 PostgreSQL 컨테이너를 사용하므로 Docker가 필요합니다.

```powershell
.\gradlew.bat test
```

## 데이터베이스 변경

테이블 변경은 `src/main/resources/db/migration`에 `V1__설명.sql` 형식으로 추가합니다.
이미 적용된 파일은 수정하지 않고 새 버전의 파일을 만듭니다.

모든 데이터 접근은 `DatabaseScope` 안에서 실행합니다. 앱은 테이블 소유자가 아닌 `uranus_app` 역할로 동작하므로,
SQL에 학교 조건을 빠뜨려도 PostgreSQL이 다른 학교의 행을 막습니다. 학교별 데이터를 담는 새 테이블에는 다음을 반드시 추가합니다.

- `uranus_app` 역할에 필요한 권한
- `enable row level security`와 `school_id = current_school_id()` 정책

`compose.yaml`의 계정은 로컬 개발 전용입니다. 운영 환경의 접속 정보는 저장소에 커밋하지 않습니다.
