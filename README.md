# 내 물건을 찾아줘 · 서버와 데이터베이스

[Flutter 앱](https://github.com/Find-My-Item-SKU/Find-item-front)과 연결하는 Spring Boot 서버입니다. JDK 21 권장, 기본 포트는 8080입니다.

## 이번 변경

팀원이 업데이트한 [MySQL v3.3 (5c6e561)](https://github.com/Find-My-Item-SKU/Find-item-back/commit/5c6e561367edbf350ef116c3a7020daa90c71aef)을 반영해 기존 서버의 신청·승인·인계 처리를 다시 수정했다. 팀의 V3.1~V3.3 SQL은 원본 그대로 사용한다. Flutter 앱도 같은 변경이 반영된 버전으로 실행한다.

기존의 회원가입·로그인·내 정보 조회에 이어, 습득자와 신청자, 관리자가 같은 물품 기록을 사용하도록 연결했다. 물품과 이미지, 보관, 알림에 쓰던 임시 구현 8개를 실제 서비스로 교체했다. 앱을 로그인 없이 열 때 보이는 예시 게시물은 서버에 등록되지 않는다.

### 습득물의 상태와 권한

| 단계 | 처리 주체와 동작 | 처리 결과 |
| --- | --- | --- |
| 1. 등록 | 습득자가 장소와 물품 정보, 사진을 제출한다. | 물품은 `STORAGE_PENDING`, 보관 기록은 `PENDING`이다. 입고 전에는 공개 목록에 나오지 않는다. |
| 2. 입고 | 관리자가 실물을 확인하고 공개할 사진을 최대 한 장 고른다. | 물품은 `STORED`가 된다. 나머지 사진은 관리자가 검증할 때만 본다. |
| 3. 신청 | 다른 회원이 소유를 증명할 특징과 사진을 제출한다. | 신청을 `SUBMITTED`로 기록한 뒤 같은 트랜잭션에서 `ADMIN_REVIEW`로 전환한다. 등록자 본인은 신청할 수 없다. |
| 4. 보완·심사 | 관리자가 증빙을 더 요청하거나 거절·승인한다. | `ADDITIONAL_INFO`에서 추가 자료를 제출하면 다시 `ADMIN_REVIEW`가 된다. 거절 사유와 처리 이력을 남긴다. |
| 5. 승인 | 관리자가 실물과 증빙을 대조해 승인한다. | 신청은 `APPROVED`, 물품은 `RETURN_IN_PROGRESS`가 된다. 같은 물품은 한 신청만 승인한다. 승인된 신청자만 수령 안내를 볼 수 있다. |
| 6. 인계 | 관리자가 신청자에게 물품을 건넨 뒤 수령을 확인한다. | 신청은 `COMPLETED`, 물품은 `RETURNED`로 바뀐다. 연결한 분실글은 `RESOLVED`, 나머지 진행 중인 신청은 `SUPERSEDED`가 된다. 수령 안내는 사라진다. |

분실물은 등록 즉시 검색할 수 있다. 작성자는 내용을 수정하거나 찾기 완료로 표시할 수 있다. 승인된 신청에 연결된 분실글은 실물 인계 시 자동으로 완료한다. 인계 전까지 해당 글의 수동 완료와 삭제를 제한한다.

### SQL v3.3 반영 사항

| 처리 | 서버 동작 |
| --- | --- |
| 최초 신청·재신청 | `ownershipDescription`, `lostAt`, `lostPlace`를 받는다. 선택한 본인 분실글은 `lostItemId`로 연결한다. 재신청은 최근 `previousRequestId`가 일치할 때만 `s08_reapply`로 새 번호를 만든다. 거절 결정과 증빙은 보존하고, 교체한 진행 건은 `SUPERSEDED`로 남긴다. |
| 보완 | 기존 번호에 증빙 버전을 올린다. 수정 전 설명은 `EVIDENCE_REVISED` 이력에 남긴다. 실제 사진만 `return_request_images`에 넣는다. 글만 보완해도 사진 개수나 경로에 영향을 주지 않는다. |
| 거절 | `s08_reject`에 사유, 유형, 제재 포함 여부를 전달한다. 근거 부족은 제외, 정보 불일치는 관리자 선택, 허위 신청과 반복 악용은 포함한다. 제재 대상만 3회 누적 시 10분 대기, 6회에 신청 정지다. |
| 승인 | `s32_approve`와 `s33_reserve`가 물품을 예약한다. 새로운 접수와 다른 신청의 심사·보완을 막는다. 다른 신청은 인계 전까지 유지한다. |
| 인계 | `s33_complete`가 승인된 신청자와 확인한 수령인의 일치 여부를 검증한다. 출고 시각·담당자, 반환, 연결한 분실글 완료, 경쟁 신청 종료와 알림까지 함께 반영한다. 한 단계라도 실패하면 전체를 되돌린다. |
| 제한 해제 | `s33_release`가 해제 전 횟수와 대기·정지 상태, 처리 관리자, 사유와 시각을 `claim_release_history`에 기록한다. 활성 제한만 해제하며 본인 처리를 차단한다. |

재신청·거절·승인은 서버가 트랜잭션을 관리한다. 인계·제한 해제 프로시저는 자체 커밋하므로 [ClaimActions](src/main/java/com/capstone/findmyitem/returnrequest/ClaimActions.java)와 [ClaimProcedures](src/main/java/com/capstone/findmyitem/returnrequest/ClaimProcedures.java)에서 외부 트랜잭션을 중단하고 호출한다. 인증된 계정에서 관리자 ID를 가져온다. SQL의 제재·인계 시각은 UTC로 처리한다.

### 주요 API

모든 경로의 앞에 `/api`를 붙인다. `{id}`는 해당 행의 물품, 입고 기록, 신청 또는 알림 ID다.

| 기능 | 요청 | 확인할 사항 |
| --- | --- | --- |
| 프로필·세션 | `PATCH /me`, `POST /auth/logout` | 닉네임 변경과 현재 세션 종료를 지원한다. 다른 기기의 로그인 세션은 유지한다. |
| 앱 동기화 | `GET /me/board`, `GET /me/feed?before={id}` | 공개 글을 100개씩 읽는다. 본인 물품별 최신 신청과 관리자용 대기열을 구분한다. 전체 신청 내역은 `GET /me/return-requests`에서 조회한다. |
| 검색·등록 | `GET /items`, `GET /map/items`, `POST /items/lost`, `POST /items/found` | 공개 가능한 글만 검색한다. 좌표가 없는 글은 지도 검색에서 제외한다. |
| 보관 | `GET /storage-locations`, `POST /admin/storage-records/{id}/confirm` | 운영 중인 장소를 선택한다. 관리자가 입고를 확인한 뒤 사진을 공개한다. |
| 신청·보완 | `POST /items/{id}/return-requests`, `POST /return-requests/{id}/evidence` | 신청자와 관리자가 증빙을 확인한다. |
| 심사·인계 | `POST /admin/return-requests/{id}/{action}` | `request-info`, `reject`, `approve`, `complete`를 구분한다. 승인은 `{"confirmed":true}`, 인계는 `{"confirmed":true,"recipientId":42}`처럼 확인한 수령 회원 번호를 함께 보낸다. |
| 거절·제한 해제 | `POST /admin/return-requests/{id}/reject`, `POST /admin/users/{id}/unlock` | 거절 시 `note`, `rejectionType`, `countsTowardLimit`를 적는다. 해제 시 `reason`은 1~500자다. |
| 수령 안내 | `GET /return-requests/{id}/pickup` | 승인 후 인계 전까지 신청자 본인만 조회한다. |
| 알림 | `PATCH /me/alerts`, `GET /notifications`, `PATCH /notifications/{id}/read` | 교내 기준점·반경·물품 분류로 알림을 설정하고 읽음 상태를 저장한다. |
| 문의·신고 | `POST /inquiries`, `POST /inquiries/{id}/replies`, `POST /items/{id}/reports`, `POST /admin/reports/{id}/review` | 관리자가 답변과 신고를 처리한다. 개인정보가 보이는 사진만 숨기고 게시물은 유지할 수 있다. |

구현은 [물품 조회·등록](src/main/java/com/capstone/findmyitem/item/controller), [사진 저장](src/main/java/com/capstone/findmyitem/image/service/PhotoStore.java), [입고](src/main/java/com/capstone/findmyitem/storage/service/CampusStorage.java), [반환 처리](src/main/java/com/capstone/findmyitem/returnrequest/Claims.java), [신청 제한](src/main/java/com/capstone/findmyitem/returnrequest/ClaimLimits.java)에서 확인할 수 있다.

## 로컬 시연 서버

기본 실행은 MySQL용이다. 로컬에서 앱을 시연할 때는 아래 두 프로필 중 하나를 선택한다. 모두 현재 컴퓨터에서만 연결을 받는다.

| 프로필 | 계정과 데이터 | 사진 저장 위치 |
|---|---|---|
| `local,campus` | H2 파일 DB에 보존 | `storage/campus/uploads` |
| `local,preview` | 종료 시 초기화되는 H2 메모리 DB | 정상 종료 시 정리하는 임시 폴더 |

```sh
read -s CAMPUS_ADMIN_PASSWORD
export CAMPUS_ADMIN_PASSWORD
./gradlew bootRun --args='--spring.profiles.active=local,campus'
unset CAMPUS_ADMIN_PASSWORD
```

관리자가 필요하면 처음에 8자 이상, UTF-8 72바이트 이내의 테스트 비밀번호를 입력한다. 비밀번호를 생략하면 관리자를 생성하지 않는다. 기본 메일은 `admin@example.test`이며 생성 전에 `CAMPUS_ADMIN_EMAIL`로 바꿀 수 있다. 기존 회원의 권한과 비밀번호는 변경하지 않는다. 앱에서 가입한 계정은 항상 일반 회원이다.

## 임시 서버와 테스트

저장소 루트에서 실행한다. 첫 번째 명령은 빌드와 단위·통합 테스트를 실행한다. 두 번째 명령은 빈 임시 서버가 필요할 때 사용한다.

```sh
./gradlew build
./gradlew bootRun --args='--spring.profiles.active=local,preview'
```

서버가 시작되면 [상태 확인](http://127.0.0.1:8080/api/health)에서 응답을 확인한다.

| 테스트 | 검증 범위 |
| --- | --- |
| [AuthTest](src/test/java/com/capstone/findmyitem/AuthTest.java) · [Phase1FoundationTest](src/test/java/com/capstone/findmyitem/Phase1FoundationTest.java) | 인증, 사용자와 관리자 권한, 기본 API 동작 |
| [CampusWorkflowTest](src/test/java/com/capstone/findmyitem/CampusWorkflowTest.java) | 재신청·승인·인계의 동시 요청, 실패 시 롤백, 제재와 해제, 입고·사진·알림·문의·신고·보관 장소 |
| [CampusPersistenceTest](src/test/java/com/capstone/findmyitem/CampusPersistenceTest.java) | 초기 스키마와 기존 H2 V4에서 이전, 재시작 후 계정·사진 보존 |
| [PhotoStoreTest](src/test/java/com/capstone/findmyitem/PhotoStoreTest.java) | 사진 공개·숨김과 실패 시 원본 보존, 증빙·미리보기 및 기존 H2 사진 읽기 |

Flutter와의 실제 HTTP 연동은 [프론트엔드의 테스트 절차](https://github.com/Find-My-Item-SKU/Find-item-front#검증)를 따른다. 이 테스트는 시연용 계정과 게시물을 생성하므로 빈 `local,preview` 서버에서 실행한다. 이번 작업에서는 H2와 별도로 격리한 MySQL에서도 같은 앱 동작을 확인했다.

**검증 결과** · 2027년 1월 2일

- 서버 `./gradlew build --offline`과 기본 테스트 31건이 통과했다. 이 중 14건의 `CampusWorkflowTest`는 임시 MySQL에서도 재실행했다.
- MySQL 신규 설치와 기존 v3.3에서 앱 마이그레이션 적용을 확인했다. 팀의 [검증 SQL](database/v33)은 03·04·06의 롤백, 사진 분리, 인계와 제한 해제 검사를 통과했다. API와 Flutter 연동 후 `02_verify.sql`의 위반 집계는 모두 0건이었다.
- 팀이 정한 버전은 MySQL 8.4다. 이번 실행은 설치되어 있던 MySQL Community 9.7로 진행했다. 이 버전에서 Flyway가 지원 범위 경고를 출력했다.
- 별도 MySQL 테스트를 재현하려면 폐기할 로컬 인스턴스에 빈 `fmi_test` 스키마와 해당 스키마만 사용하는 `fmi_temp` 계정을 준비한다. `FMI_TEST_MYSQL_PORT`, `FMI_TEST_MYSQL_PASSWORD`를 지정하고 `./gradlew test --tests '*CampusWorkflowTest' --rerun-tasks`를 실행한다. 이 테스트는 127.0.0.1에서만 동작하며 비어 있지 않은 스키마는 거부한다. 기본 테스트는 H2를 쓴다.

## 사진과 데이터 처리

- 일반 등록과 증빙 제출은 JSON을 사용한다. 사진이 있으면 `multipart/form-data`의 `data` 파트에 JSON, 반복되는 `images` 파트에 JPEG 또는 PNG를 담는다. 습득물은 최대 3장, 분실물은 1장, 반환 증빙은 누적 3장이다.
- 공개 사진만 `GET /api/items/{id}/images/{photo}`로 제공한다. `?thumbnail=true`는 긴 변 최대 320px의 목록용 미리보기다. 공개 목록은 `public_images`, 파일 조회는 `public_file_lookup`을 사용한다. 인증된 회원의 증빙은 `s33_private_key`로 확인하고, 관리자용 비공개 사진과 증빙은 권한·심사 상태를 별도로 검사한다. 저장 키는 응답에 노출하지 않는다.
- 공개 사진은 `public/items/{물품 번호}/`, 검증 사진과 증빙은 `private/members/{회원 번호}/` 아래에 저장한다. 공개·비공개 전환 시 새 파일을 만들고 커밋 후 이전 파일을 정리한다. 기존 H2 사진의 UUID 파일명도 읽을 수 있다.
- AI 외부 호출 및 실물 보관함 제어는 사용하지 않는다. 현재 심사와 실물 인계 확인은 관리자가 맡는다.
- 개발 프로필에서 비밀키를 지정하지 않으면 서버를 재시작할 때 로그인이 만료된다. 로그아웃은 해당 세션 식별자만 무효화한다. 서버가 오프라인이면 앱에서 토큰을 지우고 서버 세션 종료 여부를 안내한다.

## MySQL 개발 환경

1. .env.example을 .env로 복사하고 DB_PASSWORD와 DB_ROOT_PASSWORD를 설정합니다. 실제 비밀번호와 비밀키는 커밋하지 않습니다.
2. `docker compose --env-file .env -f infra/docker-compose.yml up -d`로 MySQL을 시작합니다.
3. IDE에서 동일한 DB 설정을 서버 환경 변수로 지정하고 기본 local 프로필에서 실행합니다. Gradle은 .env를 자동으로 읽지 않습니다.

### Flyway 적용 순서

[팀 SQL 설치와 검증](database/v33/README.md) · [ERD](database/v33/ERD.md) · [호출 규칙](database/v33/Backend.md)

| 실행 환경 | Flyway 순서 | 적용 내용 |
| --- | --- | --- |
| MySQL | V1 → V2 → V3.1 → V3.2 → V3.3 → V4 → V5 | 팀의 [MySQL 마이그레이션](src/main/resources/db/mysql) 이후 [세션 관리](src/main/resources/db/migration/V4__session_logout.sql), [교내 알림 설정과 시연 장소](src/main/resources/db/mysql/V5__campus_features.sql)를 추가한다. |
| H2 `campus`·`preview`·`test` | V1 → V2 → V3 → V4 → V5 | [H2 전용 경로](src/main/resources/db/h2)에서 기존 V3의 파일 내용과 체크섬을 유지하고 V5에서 제재·구독·신청 이력을 옮긴다. |

- Docker 초기 스키마와 시드는 V1·V2에 해당한다. 기존 v3.2는 쓰기를 멈추고 백업을 확인한 후 [사전 점검](database/v33/01_preflight.sql)을 먼저 실행한다. 팀의 Flyway v3.3을 적용한 DB에서는 V4·V5만 추가된다. 초기 SQL이나 팀 마이그레이션을 수동으로 중복 실행하지 않는다.
- MySQL의 기존 `notifications.item_id`를 그대로 사용한다. 근처 알림은 `alert_subscriptions`와 `NEARBY_CATEGORY_MATCH`를 사용하고 회원과 물품별로 중복 전송을 막는다. 기존에 사용자 지정한 보관 장소는 유지한다.
- 팀 v3.3 기준 16개 테이블에 `revoked_sessions`가 추가돼 앱 적용 후에는 Flyway 이력 테이블을 제외하고 17개 테이블, 193개 열, 뷰 4개, 트리거 15개, 프로시저 6개다. 시연 SQL은 폐기 가능한 별도 DB에서만 실행한다.
- 예전 독립 로컬 SQL이나 개발 중이던 H2용 V3를 이미 MySQL에 적용했다면 먼저 테이블과 Flyway 이력을 대조한다. 해당 이력의 자동 변환은 지원하지 않는다.
