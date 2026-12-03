-- 우리아이첫WON BE4 검토본 · MySQL 8.4
-- 적용 기준: 팀 V2로 테이블을 생성한 직후, BE4 데이터를 넣기 전.
-- 기존 데이터가 있는 환경은 필수 컬럼에 채울 값과 유일 키 중복을 먼저 확인한다.

-- 가족·분석 범위·방향·연속 구간이 같으면 알림 이벤트는 한 건이다.
ALTER TABLE review_events
    ADD UNIQUE KEY uq_review_streak (family_id, scope_key, direction, streak_start_month);

-- 같은 검토의 입력 금액이 바뀌면 기존 검토를 갱신한다.
ALTER TABLE plan_reviews
    ADD COLUMN child_id CHAR(36) NOT NULL,
    ADD COLUMN revised_monthly_budget_krw BIGINT NULL,
    ADD COLUMN plan_snapshot JSON NOT NULL,
    ADD COLUMN worker_token CHAR(36) NULL,
    ADD COLUMN lease_until DATETIME(6) NULL,
    ADD CONSTRAINT chk_be4_review_budget CHECK (revised_monthly_budget_krw >= 0),
    ADD UNIQUE KEY uq_be4_review_plan (event_id, child_id, plan_id, base_revision_no);

-- 재계산 전후의 옵션을 구분하고 같은 검토에 같은 비교 순번이 반복되지 않게 한다.
ALTER TABLE plan_review_options
    ADD COLUMN active BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN comparison_json JSON NOT NULL,
    ADD COLUMN evidence_json JSON NULL,
    ADD UNIQUE KEY uq_be4_review_comparison (review_id, comparison_no);

-- 진행 중인 회차만 open_event_key에 이벤트 ID를 갖는다. 종료한 회차의 키는 NULL이다.
ALTER TABLE plan_change_approval_rounds
    ADD COLUMN finance_version VARCHAR(128) NOT NULL,
    ADD UNIQUE KEY uq_be4_open_approval (open_event_key);

-- 기존 BE4 이력 저장문이 사용하는 컬럼 순서에 맞춘다.
ALTER TABLE plan_change_history
    ADD COLUMN goal_id CHAR(36) NOT NULL AFTER approval_round_id,
    ADD COLUMN comparison_json JSON NOT NULL,
    ADD UNIQUE KEY uq_be4_applied_event (event_id);

-- 하나의 푸시 토큰을 서로 다른 단말에 중복 등록하지 않는다.
ALTER TABLE notification_devices
    ADD COLUMN platform VARCHAR(32) NOT NULL,
    ADD UNIQUE KEY uq_be4_device_token (token_hash);

-- 가족 이벤트, 감액 검토, 비교안이 생성된 시간을 자동으로 기록한다.
ALTER TABLE review_events
    MODIFY COLUMN created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6);

ALTER TABLE plan_reviews
    MODIFY COLUMN created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6);

ALTER TABLE plan_review_options
    MODIFY COLUMN created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6);

-- 푸시 발송 시도 횟수는 0부터 시작하고, 상태가 바뀌면 수정 시간을 기록한다.
ALTER TABLE push_deliveries
    ALTER COLUMN attempt_count SET DEFAULT 0,
    MODIFY COLUMN updated_at DATETIME(6) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6);
