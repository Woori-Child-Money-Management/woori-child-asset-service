ALTER TABLE review_preferences
    MODIFY child_id CHAR(36) NULL,
    MODIFY guardian_id CHAR(36) NULL,
    MODIFY budget_krw BIGINT NULL,
    ADD selection_mode VARCHAR(12) NOT NULL DEFAULT 'SELECTED';

ALTER TABLE review_preparations
    ADD plan_id CHAR(36) NULL,
    ADD revision_no INT NULL;

-- 이전 대기 작업에는 감지 당시 여력과 계획 버전이 없다.
UPDATE review_preparations SET status='SUPERSEDED' WHERE status='QUEUED';
