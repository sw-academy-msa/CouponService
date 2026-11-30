# 맞춤형 캠페인 교체

TARGETED 생성 시 같은 코드의 TARGETED 캠페인이 PAUSED이면 기존 코드를 `OLD_<32자리 UUID>`로 보관하고 새 DRAFT 캠페인을 원래 코드로 생성합니다. 보관 코드는 36자로 코드 형식과 DB의 varchar(40)을 충족하며 이미 있는 코드와 요청 코드가 아닌지 확인합니다. ACTIVE, DRAFT, ENDED 및 CLAIM, MEMBER 중복은 `CAMPAIGN_CODE_IN_USE`(409)입니다. DRAFT는 발급 0건이어도 교체하지 않아 동시 생성 요청 중 하나만 성공합니다.

PostgreSQL 트랜잭션 advisory lock으로 모든 캠페인 생성을 직렬화하므로 기존 행이 없는 최초 생성과 보관 코드 충돌도 보호합니다. 기존 행은 추가로 비관적 쓰기 잠금으로 잠그고, 코드 변경을 flush한 뒤 새 행을 저장합니다. 실패하면 기존 코드 변경까지 롤백됩니다. 생성 외 발급 경로와 예산 규칙은 변경하지 않습니다.

TARGETED 코드가 `ruleCode_DEMO` 또는 `ruleCode_NORMAL`과 다르면 활성화는 `CAMPAIGN_ARCHIVED`(409), 쿠폰 정의가 RETIRED이면 `CAMPAIGN_DEFINITION_RETIRED`(409)입니다. 생성 요청의 code, ruleCode, demo 일치 검증은 원래 없으며 이번에도 추가하지 않습니다. 따라서 비표준 코드로 만든 기존 TARGETED도 활성화할 수 없습니다.

기존 campaign_id는 유지되어 발급 쿠폰, 잠금(issue_id 연결), 통계, 이력 및 멱등 기록을 이동하거나 지우지 않습니다. 보관 후에도 발급 쿠폰의 조회와 사용 가능 상태는 기존 조건을 따릅니다. `(campaign_id, account_id, subject_key)` 유니크는 새 캠페인에서 새로 시작하므로 같은 사람과 상품에 다시 발급할 수 있습니다. `(source, source_ref)` 멱등 제약은 그대로여서 같은 원본 이벤트의 중복 발급은 허용하지 않습니다.

진행 중인 coupon_pending_targets는 완료 시 payload의 campaignCode로 현재 캠페인을 다시 찾습니다. 교체 후 새 캠페인이 ACTIVE이고 기간, ruleCode, demo, 기한 등 기존 조건을 만족하면 새 캠페인으로 발급될 수 있습니다. DRAFT 중 완료되면 기존 로직대로 발급 없이 DONE이 될 수 있습니다. 재처리 정책은 바꾸지 않습니다.

운영자 응답에 definitionId를 추가하여 정의 종료 전에 연결된 진행 중 캠페인 코드를 표시할 수 있습니다. 스키마 마이그레이션은 없습니다. 서버 선배포를 권장합니다. 이전 FE도 동작하지만 보관 안내와 상세 오류 문구가 없습니다. FE 선배포도 응답 필드 누락을 허용하므로 안전하나 서버 반영 전에는 교체가 동작하지 않고 연결 목록을 확인할 수 없다는 안내가 표시됩니다.
