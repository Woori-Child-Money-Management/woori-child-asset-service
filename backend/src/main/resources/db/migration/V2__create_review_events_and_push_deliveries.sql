CREATE TABLE review_events (
    id CHAR(36) PRIMARY KEY,
    family_id CHAR(36) NOT NULL,
    scope_key CHAR(64) COLLATE utf8mb4_bin NOT NULL,
    baseline_analysis_id CHAR(36) NOT NULL,
    direction VARCHAR(10) NOT NULL,
    streak_start_month DATE NOT NULL,
    detected_month DATE NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    closed_by_user_id CHAR(36),
    closed_at DATETIME(6),
    UNIQUE KEY uq_review_streak (family_id, scope_key, direction, streak_start_month)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE push_deliveries (
    event_id CHAR(36) PRIMARY KEY,
    device_id CHAR(36),
    status VARCHAR(28) NOT NULL,
    attempt_count INT NOT NULL DEFAULT 0,
    provider_request_id VARCHAR(128),
    last_attempted_at DATETIME(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    INDEX ix_push_pending (status, updated_at),
    FOREIGN KEY (event_id) REFERENCES review_events(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
