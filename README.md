# 내 물건을 찾아줘 · 서버와 데이터베이스

[Flutter 앱](https://github.com/Find-My-Item-SKU/Find-item-front)과 연결하는 Spring Boot 서버입니다. JDK 21 권장, 기본 포트는 8080입니다.

## 임시 서버와 테스트

저장소 루트에서 실행합니다. preview는 H2 메모리 DB를 사용하며 종료 시 데이터가 초기화됩니다.

```sh
./gradlew test
./gradlew bootRun --args='--spring.profiles.active=local,preview'
```

상태 확인은 GET /api/health를 사용합니다. 회원가입, 로그인과 내 정보 조회가 구현되어 있습니다. AI는 모의 응답이며 물품과 심사 흐름은 현재 앱 내부 시연용입니다.

## MySQL 개발 환경

1. .env.example을 .env로 복사하고 DB_PASSWORD와 DB_ROOT_PASSWORD를 설정합니다. 실제 비밀번호와 비밀키는 커밋하지 않습니다.
2. `docker compose --env-file .env -f infra/docker-compose.yml up -d`로 MySQL을 시작합니다.
3. IDE에서 동일한 DB 설정을 서버 환경 변수로 지정하고 기본 local 프로필에서 실행합니다. Gradle은 .env를 자동으로 읽지 않습니다.

database/에는 초기 스키마와 시드가 있습니다. 공통 Flyway 이력은 src/main/resources/db/migration/에 있습니다.

## DB v3.3 · 승인과 물품 인계

[설치와 검증](database/v33/README.md) · [ERD](database/v33/ERD.md) · [상태 전이와 호출 규칙](database/v33/Backend.md)

기존 MySQL 3.2는 기동 전 database/v33/01_preflight.sql로 확인하세요. 로컬과 팀 서버는 같은 Flyway V1, V2, V3_1, V3_2, V3_3을 적용합니다. H2 preview는 V1·V2만 사용합니다. 시연 SQL은 폐기 가능한 별도 DB에서만 실행하세요.
