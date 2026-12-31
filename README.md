# Uranus School Server

학교 시간표 서비스 Uranus School의 API 서버입니다.

## 기술 구성

- Java 25, Spring Boot 4.2, Gradle
- PostgreSQL 18
- Spring JDBC, Flyway
- 자동 편성: Timefold Solver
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
| `URANUS_GITHUB_CLIENT_ID`, `URANUS_GITHUB_CLIENT_SECRET` | 개발자 포털의 로그인에 쓰는 GitHub OAuth 앱. 없으면 개발자만 로그인할 수 없고 나머지는 그대로 동작합니다. |
| `URANUS_FIREBASE_KEY` | 모바일 푸시 알림에 쓰는 Firebase 서비스 계정의 키 파일을 Base64로 바꾼 값. 없으면 푸시만 보내지 않습니다. 아래 "푸시 알림" 참고 |

## 배포

`main`에 병합하면 GitHub Actions가 이미지를 `ghcr.io/jaejun090210/uranus-school-server:latest`로 올립니다.
`compose.prod.yaml`은 이 이미지를 PostgreSQL과 함께 실행합니다. HTTPS는 앞에 둔 Nginx Proxy Manager가 처리합니다.

Portainer에서는 Stacks → Add stack → Git Repository에서 이 저장소와 `compose.prod.yaml`을 지정하고 환경 변수를 입력합니다.
업데이트할 때는 스택의 Pull and redeploy에서 Re-pull image and redeploy를 켭니다.

Nginx Proxy Manager에서는 Proxy Host를 만들어 도메인을 `http://서버의 내부 IP:3020`으로 연결하고 SSL 인증서를 발급합니다.

위의 설정과 함께 다음 환경 변수가 필요합니다. `URANUS_JWT_SECRET`도 반드시 넣어야 합니다.

| 환경 변수 | 설명 |
|---|---|
| `SERVER_PORT` | 프록시가 연결할 포트. 없으면 3020입니다. |
| `DB_PASSWORD` | PostgreSQL 비밀번호. 처음 실행할 때 정해지며, 나중에 이 값만 바꾸면 접속할 수 없습니다. |

`SERVER_PORT`는 HTTPS가 아니므로 인터넷에 바로 열지 않습니다. 데이터는 `postgres-data` 볼륨에 있으며 자동으로 백업하지 않습니다.

## API

| 경로 | 사용자 | 기능 |
|---|---|---|
| `/api/v1/auth` | 모두 | 로그인, 토큰 갱신, 로그아웃, 내 정보, 비밀번호 변경 |
| `/api/v1/operator/schools` | 운영자 | 학교 등록, 학교 관리자 계정 발급·초기화·비활성화 |
| `/api/v1/student/school`, `/timetable`, `/notices`, `/news` | 학생 (로그인 없음) | 학교 이름과 학급 목록, 학급의 주간 시간표, 우리 반 공지와 소식 |
| `/api/v1/teacher/directory`, `/timetable` | 교사, 학교 관리자 | 볼 수 있는 학급·교사·교실 목록, 본인·학급·교사·교실의 주간 시간표 |
| `/api/v1/admin/school`, `/settings`, `/accounts` | 학교 관리자 | 학교 코드 재발급, 학교 설정, 교사 계정 발급·초기화·비활성화 |
| `/api/v1/admin/subjects`, `/rooms`, `/teachers` | 학교 관리자 | 과목, 교실, 교사 (학기가 바뀌어도 그대로 사용) |
| `/api/v1/admin/terms` | 학교 관리자 | 학기와 학기별 일과(`/schedule`), 학급(`/classes`), 교사 조건(`/teacher-conditions`), 수업(`/lessons`) |
| `/api/v1/admin/terms/{id}/timetable-check`, `/timetables` | 학교 관리자 | 편성 전 자료 검사, 자동 편성 시작, 시간표 목록 |
| `/api/v1/admin/timetables/{id}` | 학교 관리자 | 결과 확인, 중지(`/stop`), 복사(`/copy`), 수업 옮기기와 맞바꾸기(`/blocks`), 공개(`/publication`) |
| `/api/v1/admin/substitutions` | 학교 관리자 | 대강 배정, 변경, 취소 |
| `/api/v1/admin/makeups` | 학교 관리자 | 보강 추가, 취소 |
| `/api/v1/admin/requests` | 학교 관리자 | 교사가 낸 대강과 보강 신청의 승인, 반려 |
| `/api/v1/admin/closures` | 학교 관리자 | 휴일이나 다른 활동을 하는 시간의 수업 삭제, 되돌리기 |
| `/api/v1/teacher/substitutions` | 교사 | 자신이 빠지거나 대신하는 대강과 사유 |
| `/api/v1/teacher/makeups` | 교사 | 자신의 보강과 사유 |
| `/api/v1/teacher/requests` | 교사 | 대강과 보강 신청, 대신할 교사의 수락과 거절, 신청 취소 |
| `/api/v1/teacher/swaps` | 교사 | 바꿀 수 있는 수업(`/options`), 교체 요청, 수락(`/acceptance`), 거절(`/rejection`), 요청 취소(`/withdrawal`) |
| `/api/v1/teacher/news` | 교사, 학교 관리자 | 나에게 온 소식 |
| `/api/v1/student/device`, `/teacher/device` | 학생, 교사, 학교 관리자 | 푸시 알림을 받을 기기의 등록(PUT)과 해제 |
| `/api/v1/teacher/notices` | 교사, 학교 관리자 | 공지 조회, 작성, 수정, 삭제 |
| `/api/v1/admin/notices/{id}/pin` | 학교 관리자 | 공지 고정과 해제 |
| `/api/v1/admin/swaps` | 학교 관리자 | 교체 승인(`/approval`), 반려(`/return`), 반영한 교체 되돌리기(`/cancellation`) |
| `/api/v1/admin/terms/{id}/excel` | 학교 관리자 | 기초 자료 양식 내려받기(GET)와 올리기(POST) |
| `/api/v1/admin/accounts/excel` | 학교 관리자 | 교사 계정 일괄 발급 양식(GET)과 발급(POST) |
| `/api/v1/admin/timetables/{id}/excel` | 학교 관리자 | 학급별, 교사별, 전체 교사 시간표 내려받기 |
| `/api/v1/developer/auth` | 개발자 | GitHub 로그인(`/github`), 토큰 갱신, 로그아웃 |
| `/api/v1/developer/me`, `/keys` | 개발자 | 내 정보, API 키 발급·재발급(`/secret`)·삭제, 조회 신청과 취소(`/request`), 30일의 호출 수(`/usage`) |
| `/api/v1/admin/api-keys`, `/api-key-requests` | 학교 관리자 | API 키의 신청 승인(`/approval`)과 거절(`/rejection`), 중지와 다시 사용(`/stop`) |
| `/api/v1/operator/developers`, `/api-keys` | 운영자 | 개발자와 키 목록, 개발자 제한(`/block`), 키 중지(`/stop`) |
| `/api/open/v1` | 외부 프로그램 | API 키로 하는 조회. 아래 "API 키로 하는 조회" 참고 |

- 교사와 학교 관리자는 `schoolCode`를 함께 보내 로그인하고, 운영자는 `schoolCode` 없이 로그인합니다.
- 갱신 토큰은 한 번만 쓸 수 있습니다. 이미 쓴 토큰을 다시 보내면 세션이 끝나므로, 앱은 갱신 요청을 동시에 보내지 않아야 합니다.
- 요일은 1(월)~5(금)로 표시합니다. 수업의 `blocks`는 주당 시수를 나누는 방식이며, `[2, 1]`은 2시간 연속 한 번과 1시간 한 번입니다.
- 학급 수업과 이동수업 묶음은 모두 `lessons`로 다룹니다. 이동수업 묶음은 학급과 `sections`(분반)가 여러 개입니다.
- 오류 응답의 `code` 값으로 오류 종류를 구분합니다.

## 시간표 조회

- 공개된 시간표만 `date`가 속한 주의 월~금으로 보여줍니다. `date`가 없으면 이번 주입니다. 주 중간에 새 시간표가 시작되면 날짜마다 그 날 적용되는 것을 보여줍니다. 시간표가 없는 날은 `inTerm`으로 학기가 아닌 날과 공개 전을 구분합니다.
- 학급은 학기마다 새로 만들어지므로 `grade`와 `number`로 찾습니다. 교사용은 `teacherId`나 `roomId`로도 찾고, 아무것도 없으면 본인입니다.
- 학생은 요청마다 `X-School-Code` 헤더에 학교 코드를 보냅니다. 교사 이름은 학교 설정에 따라 서버에서 가립니다.
- 이동수업은 분반을 모두 `sections`에 담습니다. 학생이 고른 분반은 서버에 저장하지 않으므로, 앱이 `lessonId`와 `subjectId`로 기억합니다.
- 응답의 `ETag`를 `If-None-Match`로 다시 보내면 바뀌지 않았을 때 304로 답합니다.
- 같은 주소에서 틀린 학교 코드를 1분에 10번 넘게 보내면 5분 동안 막습니다. 그 주소에서 이미 맞게 쓰던 코드는 계속 쓸 수 있습니다. 웹 서버나 프록시를 거친 요청은 `X-Forwarded-For`에 적힌 주소로 셉니다. 같은 컴퓨터나 사설망에서 온 것만 믿으므로, 웹 서버와 프록시는 사설망으로 연결해야 합니다.

## 대강, 교체, 보강, 수업 삭제

- 공개한 시간표는 바꾸지 않고, 대강과 교체를 날짜와 수업(`blockId`)에 붙는 변경으로 저장합니다. `blockId`는 주간 시간표에 있는 수업의 `id`이고, 날짜는 주간 시간표대로라면 그 수업을 하는 날입니다. 교체로 옮긴 수업도 원래 날짜(`movedFrom.date`)로 찾습니다.
- 날짜별 변경을 반영한 수업은 `DailyLessons`의 SQL에서만 정하고, 시간표 조회와 충돌 검사(`DayPlan`)가 함께 씁니다.
- 이미 시작한 수업은 바꿀 수 없습니다.
- 다른 시간표를 공개하거나 공개를 취소해서 없어질 대강, 교체, 보강이 있으면 `CHANGES_WILL_BE_CANCELLED`와 함께 목록(`issues`의 `substitution`, `swap`, `makeup` 중 하나)을 반환하고 아무것도 바꾸지 않습니다. `cancelChanges`를 `true`로 다시 보내면 취소하고 진행합니다.
- 사유는 관리자와 관련 교사에게만 보냅니다. 주간 시간표에는 담지 않습니다.

주간 시간표에는 다음과 같이 나타납니다.

| 값 | 뜻 |
|---|---|
| `sections[].teachers` | 그 날 실제로 수업하는 교사 |
| `sections[].originalTeachers` | 대강이면 원래 담당 교사, 아니면 `null` |
| `lessons[].movedFrom` | 교체로 옮겨 온 수업의 원래 날짜와 교시 |
| `lessons[].makeup` | 보강이면 `true`. 이때 `id`는 보강의 `id`이며, 대강과 교체의 `blockId`로 쓸 수 없습니다. |
| `removed` | 원래 이 날이지만 하지 않는 수업. 교체면 `movedTo`에 옮겨 간 날짜와 교시가 있고, 삭제한 수업이면 `closure`가 있습니다. 대강으로 빠진 교사의 시간표에도 있습니다. |

대강은 같은 시간에 수업이나 다른 대강이 있거나 수업할 수 없는 시간인 교사에게 배정할 수 없습니다.

교체는 같은 학급에서 길이가 같은 두 교사의 수업을 오늘부터 4주 안에서 맞바꿉니다. 이동수업과 교사가 여러 명인 수업은 교체할 수 없습니다.

- 상태는 `PEER_PENDING`(상대 확인 대기) → `ADMIN_PENDING`(관리자 승인 대기) → `APPLIED`(반영됨)이며, 학교 설정이 상대 교사만 승인하는 방식이면 수락할 때 바로 반영합니다. 그 밖에 `REJECTED`(거절), `RETURNED`(반려), `CANCELLED`(취소), `EXPIRED`(만료)가 있습니다.
- 만료는 저장하지 않고 조회할 때 `expiresAt`으로 판단합니다.
- 반영하기 직전에 다시 검사합니다. 그사이 시간표가 바뀌어 겹치면 오류 대신 `CANCELLED`인 요청을 반환하고 `note`에 이유를 적습니다. 앱은 응답의 `status`를 확인해야 합니다.

보강은 정한 날짜의 빈 시간에 한 반의 수업을 한 번 더 합니다. 주간 시간표에 없는 수업이라 `makeup`에 따로 저장합니다.

- 날짜, 교시, 이어서 할 길이(`length`), 반, 과목, 교사, 교실, 사유를 정합니다. 교실과 사유는 비워 둘 수 있습니다.
- 반, 교사, 교실이 모두 비어 있어야 합니다. 아니면 `CLASS_BUSY`, `TEACHER_BUSY`, `ROOM_BUSY`로, 교사가 수업할 수 없는 시간이면 `TEACHER_UNAVAILABLE`로 거절합니다. 수업이 있는 시간에 넣으려면 그 수업을 먼저 삭제해야 합니다.
- 보강이 시작하기 전까지 취소할 수 있습니다. 보강은 교체하거나 대강을 배정할 수 없습니다.
- 다른 시간표를 공개하면 새 시간표의 수업과 겹치는 보강만 취소합니다.

교사는 대강과 보강을 신청할 수 있습니다. 관리자가 직접 넣는 것과 같은 조건으로 검사합니다.

- 대강(`/requests/substitution`)은 빠지는 교사가 대신할 교사를 정해 신청합니다. 대신할 교사가 수락하면 관리자가 승인합니다. 로그인 계정이 없는 교사에게는 신청할 수 없습니다(`NO_ACCOUNT`).
- 보강(`/requests/makeup`)은 자신이 할 것만 신청하고, 관리자가 바로 승인합니다.
- 상태는 교체와 같습니다. 대강은 `PEER_PENDING`, 보강은 `ADMIN_PENDING`에서 시작합니다. 교체와 달리 학교 설정에 관계없이 관리자가 승인합니다.
- 승인할 때 다시 검사합니다. 그사이 시간표가 바뀌어 할 수 없으면 오류 대신 `CANCELLED`인 신청을 반환하고 `note`에 이유를 적습니다.
- 승인해서 만든 대강이나 보강이 나중에 취소되면 신청도 `CANCELLED`로 보입니다.

수업 삭제는 휴일이거나 다른 활동을 하는 시간의 수업을 없앱니다.

- 날짜와 교시(`firstPeriod`, `lastPeriod`), 대상(`wholeSchool`이나 `targets`)을 정합니다. 두 교시가 모두 `null`이면 하루 전체입니다. 첫 교시가 시작하기 전까지 없애거나 되돌릴 수 있습니다.
- 시간표가 아니라 날짜에 붙으므로 다른 시간표를 공개해도 남습니다.
- 이어서 하는 수업의 일부 교시만 없애면 하는 교시는 `lessons`에, 하지 않는 교시는 `removed`에 나뉘어 나옵니다. 이런 수업은 교체할 수 없습니다.
- 이동수업은 듣는 반이 하나라도 남으면 교사와 교실의 시간표에 그대로 있고, 하지 않는 반의 시간표에서만 빠집니다.
- 그 시간에 있던 대강, 교체, 보강은 `CHANGES_WILL_BE_CANCELLED`로 목록을 알린 뒤, `cancelChanges`가 `true`이면 함께 취소합니다. 교체를 취소하면 다른 날로 옮긴 수업도 원래 때로 돌아갑니다.
- 돌아올 수업이 그사이 넣은 다른 수업과 학급, 교사, 교실이 겹치면 `RETURN_CLASH`로 거절합니다.
- 이유는 교사에게만 보냅니다. 학생의 시간표에서는 `closure.reason`이 `null`이고, 소식에는 담지 않습니다.

## 공지사항

- 공지는 쓴 때의 학기에 속하며, 조회하면 이번 학기의 공지를 모두 보여줍니다. 방학에는 다가올 학기를 씁니다. 고정한 것이 먼저이고 그다음은 최신순입니다.
- 대상은 학교 전체(`wholeSchool`)이거나 `targets`의 학년과 반입니다. `number`가 `null`이면 그 학년 전체입니다. 학교 전체는 관리자만 고를 수 있습니다.
- 쓴 사람만 고칠 수 있고, 쓴 사람과 관리자가 지울 수 있습니다. 고치면 `editedAt`에 시각이 남습니다. 고정은 관리자만 3개까지 할 수 있으며 수정으로 치지 않습니다.
- 내용은 줄바꿈이 있는 글자 그대로입니다. 주소를 링크로 바꾸는 것은 앱이 합니다.
- 학생에게 보내는 작성자 이름은 학교 설정에 따라 가리거나 `null`로 보냅니다. 읽었는지는 서버에 저장하지 않습니다.

## 소식

앱이 알림으로 보여줄 일을 `news`에 남깁니다. 그 일을 저장하는 트랜잭션에서 `NewsWriter`로 함께 적습니다.

- `/news`는 최근 하루의 소식을 모두 보냅니다. 앱이 1분마다 확인하고 처음 보는 `id`만 알립니다. 어디까지 받았는지는 서버에 저장하지 않습니다.
- 받는 사람은 소식을 적을 때 정합니다. 스스로 한 일은 본인에게 보내지 않습니다.
- 문장은 앱이 만듭니다. 서버는 종류(`kind`)와 수업, 날짜 같은 내용(`detail`)만 보냅니다. 사유는 담지 않고, 학생에게는 교사 이름도 보내지 않습니다.
- 30일이 지난 소식은 그 학교에 새 소식을 적을 때 지웁니다.

## 푸시 알림

소식을 적을 때 `push_queue`에도 넣고, `PushSender`가 꺼내서 받을 기기마다 Firebase로 보냅니다. 받는 사람은 `/news`와 같습니다.

- 앱을 열 때마다 `PUT /student/device`나 `/teacher/device`로 등록합니다. 기기 주소(`address`)는 Firebase 설치 ID입니다. 받을 알림이 없으면 등록을 지웁니다.
- 학생은 학년과 반만, 교사는 로그인만 연결합니다. 교사가 로그아웃하거나 비밀번호를 바꾸거나 계정이 정지되면 등록도 함께 지워집니다. 학교 코드를 다시 발급하면 그 학교 학생의 등록을 모두 지웁니다.
- 문장은 서버가 만듭니다(`PushText`). PC 앱의 알림과 같게 쓰되 잠금 화면에 보이고 Google을 거치므로 교사 이름과 사유는 적지 않습니다.
- 앱을 지운 기기는 Firebase의 답을 받고 지웁니다. 90일 동안 앱을 열지 않은 기기도 지웁니다.
- 잠시 보낼 수 없으면 간격을 늘려 가며 모두 네 번까지 시도합니다. 1시간이 지난 소식은 보내지 않습니다.

Firebase 콘솔의 프로젝트 설정 → 서비스 계정에서 받은 키 파일을 다음과 같이 바꿔 `URANUS_FIREBASE_KEY`에 넣습니다. 운영 환경에서는 Portainer의 스택 환경 변수에 넣고 다시 배포합니다. 이 키가 있으면 누구나 알림을 보낼 수 있으므로 저장소에 올리지 않습니다.

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("키 파일의 경로")) | Set-Clipboard
```

## 개발자와 API 키

학교 밖의 개발자가 학교의 자료를 조회할 수 있게 키를 발급합니다.

- 개발자는 GitHub으로 로그인합니다. 포털이 받은 `code`를 서버에 보내면 서버가 GitHub에 확인하고 우리 토큰을 줍니다. 공개된 번호, 아이디, 이름만 저장하고 GitHub의 토큰은 저장하지 않습니다. `state` 확인과 PKCE의 `codeVerifier` 생성은 포털이 합니다.
- 키 하나는 학교 한 곳에만 쓰며, 개발자 한 명이 5개까지 만듭니다. 키의 값은 해시만 저장하므로 발급할 때만 보여줄 수 있습니다.
- 학생 앱과 같은 조회는 키를 만들면 바로 쓸 수 있습니다. 나머지 조회(`ApiPermission`)는 용도와 함께 신청하고 학교 관리자가 승인해야 `permissions`에 들어갑니다. 신청은 키마다 한 번에 하나이며, 새로 쓸 조회만 담습니다.
- 학교 관리자에게는 신청한 적이 있는 키만 보입니다. 운영자에게는 모든 키가 보입니다.
- 학교의 중지(`schoolStop`)와 운영자의 중지(`operatorStop`)는 따로입니다. 운영자가 개발자를 제한하면 로그인해서 이유(`block`)를 볼 수 있지만 키를 만들거나 신청할 수 없습니다.
- 개발자의 요청은 `DatabaseScope.developer`에서 실행하므로 다른 개발자의 키는 보이지 않습니다.

## API 키로 하는 조회

외부 프로그램은 요청마다 `Authorization: Bearer {API 키}`와 `X-School-Code: {학교 코드}`를 함께 보냅니다. 조회(GET)만 할 수 있습니다.

| 경로 (`/api/open/v1`) | 필요한 승인 | 내용 |
|---|---|---|
| `/school` | 없음 | 학교 이름과 학급 목록 |
| `/timetable?grade&number&date` | 없음 | 학급의 주간 시간표 |
| `/notices?grade&number`, `/news?grade&number` | 없음 | 그 반의 공지와 최근 하루의 소식 |
| `/directory`, `/teachers/{id}/timetable?date`, `/rooms/{id}/timetable?date` | `TIMETABLES` | 교사와 교실 목록, 교사와 교실의 주간 시간표 |
| `/subjects`, `/rooms`, `/teachers`, `/terms`, `/terms/{id}/schedule`, `/classes`, `/teacher-conditions`, `/lessons` | `MASTER_DATA` | 기초 자료 |
| `/substitutions?from&to`, `/makeups?from&to`, `/closures?from&to`, `/swaps?from` | `CHANGES` | 대강, 보강, 수업 삭제, 교체 |
| `/settings` | `SETTINGS` | 학교 설정 |
| `/terms/{id}/timetables`, `/timetables/{id}` | `DRAFTS` | 초안을 포함한 모든 시간표 |

- 승인이 필요 없는 조회는 학생 앱과 같은 내용입니다. 승인받은 키에도 교사 이름을 학교 설정대로 가려서 보냅니다.
- 사유는 `CHANGE_REASONS`가 있는 키에만 보내고 나머지에는 `null`로 보냅니다. 교사와 교실 시간표의 삭제한 이유도 같습니다.
- 교사에 연결된 계정과 학교 코드는 어떤 키에도 보내지 않습니다.
- 키마다 1분에 60번, 하루(서울 시각)에 10,000번까지입니다. 넘으면 429와 함께 `Retry-After`에 기다릴 초를 적습니다. 막은 요청과 학교 코드가 틀린 요청은 세지 않고, 승인이 없어 거절한 요청과 304는 셉니다.
- 키, 중지, 제한, 학교 코드를 요청마다 확인하므로 바꾸면 바로 적용됩니다.
- 조회를 추가할 때는 `OpenScope`의 `likeStudents`나 `approved`를 써서 필요한 승인을 정합니다.

## 엑셀

- 파일은 `multipart/form-data`의 `file`로 올리며 최대 5MB입니다.
- 오류가 하나라도 있으면 아무것도 저장하지 않고 `EXCEL_INVALID`와 함께 `issues`(시트, 행, 열, 이유)를 반환합니다.
- 이름이 같은 자료는 수정하고 없으면 추가하며, 파일에 없는 자료는 삭제하지 않습니다.
- 계정 발급 응답에 담긴 임시 비밀번호는 다시 받을 수 없습니다.

## 자동 편성

- 편성을 시작하면 현재 수업을 시간표에 복사하고 대기열에 넣습니다. 이후 기초 자료를 고쳐도 이미 만든 시간표는 바뀌지 않습니다.
- 학교당 한 개, 서버 한 대당 두 개(`uranus.generation.workers`)까지 동시에 계산하며, 편성 하나가 CPU 코어 하나를 사용합니다.
- 서버가 멈추면 30초 뒤 다른 서버나 다시 켜진 서버가 처음부터 다시 계산합니다.
- 계산에는 Timefold를 사용합니다. `ChainMove`와 `RelatedSwapFilter`는 Timefold의 내부 클래스를 사용하므로, 버전을 올릴 때는 `PlanSolverTests`를 확인해야 합니다.
- 편성 결과와 직접 수정한 시간표는 모두 `TimetableChecker`로 검사하며, 필수 조건을 어기면 공개할 수 없습니다.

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
- `school_id`를 포함한 외래 키 (외래 키 검사는 행 보안을 거치지 않음)

`compose.yaml`의 계정은 로컬 개발 전용입니다. 운영 환경의 접속 정보는 저장소에 커밋하지 않습니다.
