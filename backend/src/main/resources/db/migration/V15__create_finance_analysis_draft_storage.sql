CREATE TABLE finance_analysis_drafts (
    family_id CHAR(36) NOT NULL,
    analysis_id CHAR(36) NOT NULL,
    scope_version VARCHAR(128) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    draft_snapshot JSON NULL,
    PRIMARY KEY (family_id, analysis_id),
    INDEX ix_finance_drafts_expiry (expires_at),
    FOREIGN KEY (family_id) REFERENCES families (id)
) ENGINE=InnoDB;

CREATE TABLE finance_analysis_start_requests (
    family_id CHAR(36) NOT NULL,
    user_id CHAR(36) NOT NULL,
    request_key CHAR(36) NOT NULL,
    scope_version VARCHAR(128) NOT NULL,
    lease_token CHAR(36) NULL,
    expires_at DATETIME(6) NOT NULL,
    analysis_id CHAR(36) NULL,
    unavailable_response JSON NULL,
    PRIMARY KEY (family_id, user_id, request_key),
    INDEX ix_finance_start_expiry (expires_at),
    FOREIGN KEY (family_id) REFERENCES families (id),
    FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB;
