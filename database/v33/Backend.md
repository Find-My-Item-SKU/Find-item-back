# v3.3 백엔드 연동

## 반환 신청 상태 전이

```mermaid
stateDiagram-v2
    [*] --> SUBMITTED
    SUBMITTED --> AI_PROCESSING
    SUBMITTED --> ADMIN_REVIEW
    AI_PROCESSING --> ADMIN_REVIEW
    ADMIN_REVIEW --> ADDITIONAL_INFO
    ADDITIONAL_INFO --> AI_PROCESSING
    ADDITIONAL_INFO --> ADMIN_REVIEW
    ADMIN_REVIEW --> APPROVED
    ADMIN_REVIEW --> REJECTED
    APPROVED --> COMPLETED
    SUBMITTED --> SUPERSEDED
    AI_PROCESSING --> SUPERSEDED
    ADMIN_REVIEW --> SUPERSEDED
    ADDITIONAL_INFO --> SUPERSEDED
```

REJECTED·SUPERSEDED·COMPLETED는 종료 상태입니다. 재신청은 이전 행을 보존하고 새 행을 생성합니다. AI 결과가 COMPLETED 또는 FAILED이면 새 attempt_no로 재시도합니다.

| 단계 | 습득물 | 보관 | 연결 분실물 |
|---|---|---|---|
| 신청 가능 | STORED | STORED, 확인자와 입고 시각 필수 | SEARCHING |
| 승인 | RETURN_IN_PROGRESS | STORED | 기존 상태 유지 |
| 인계 | RETURNED | RETURNED, 출고 시각과 담당자 | RESOLVED |

## 호출 규칙

아래 물음표는 서버에서 바인딩하는 값입니다. 관리자와 회원 ID는 인증 정보로 검증합니다. 실물 인계 직전에 담당자가 수령인의 신원을 확인해야 합니다.

| 기능 | 호출 예시 | 순서 |
|---|---|---|
| 재신청 | `CALL s08_reapply(?,?,?,?,@new_id)` | 습득물, 회원, 직전 신청, 소유 근거 |
| 거절 | `CALL s08_reject(?,?,?,?,?)` | 신청, 관리자, 사유, 거절 유형, 제재 포함 여부 |
| 승인 | `CALL s32_approve(?,?,?)` | 신청, 관리자, 심사 메모 |
| 인계 | `CALL s33_complete(?,?,?)` | 승인 신청, 담당 관리자, 확인한 수령 회원 |
| 제재 해제 | `CALL s33_release(?,?,?)` | 제한 회원, 처리 관리자, 해제 사유 |
| 사진 | `CALL s33_private_key(?,?,?,@file_key)` | 인증 회원, ITEM 또는 EVIDENCE, 사진 또는 증빙 번호 |

- 처음 세 호출은 서버가 트랜잭션을 열고 성공 시 커밋, 실패 시 전체 롤백합니다. 최초 신청은 return_requests에 SUBMITTED로 등록하고 같은 트랜잭션에서 return_request_history에 기록합니다.
- 인계와 해제는 자체 트랜잭션입니다. 진행 중인 트랜잭션 없이 전용 연결에서 단독 호출하세요. Spring에서는 외부 트랜잭션을 중단하고 호출합니다. 중복 요청이나 자격 불일치는 SQLSTATE 45000으로 거절합니다.
- 해제는 활성 관리자만 다른 회원에게 적용합니다. 정지나 대기가 유효할 때 기존 상태를 기록하고 누적 횟수를 0으로 설정합니다. 기존 거절 이력은 남습니다. 제재 횟수 대조 시 마지막 해제 이후의 건만 집계하세요.
- 공개 목록은 public_images에서 읽습니다. 사진 조회는 서버 세션에서 얻은 회원 ID를 사용하고 같은 연결에서 SELECT @file_key로 결과를 읽어 NULL이면 거절합니다. 클라이언트가 임의로 지정한 회원 번호를 전달하지 마세요. 저장 키는 서버 내부에서만 사용하세요.
- 파일 조회 전용 DB 계정은 공개 뷰 SELECT와 s33_private_key EXECUTE로 제한합니다. 비공개 뷰와 원본 테이블 직접 조회는 허용하지 않습니다. 업무 프로시저는 INVOKER이므로 서버 역할에 필요한 DML만 부여하고 최종 사용자에게 DB 연결을 제공하지 않습니다. 직접 DML은 감사 절차를 우회할 수 있습니다.
- API와 파일 저장소 연동은 별도입니다. 신규 인계 및 제재 해제 시각은 UTC입니다.
