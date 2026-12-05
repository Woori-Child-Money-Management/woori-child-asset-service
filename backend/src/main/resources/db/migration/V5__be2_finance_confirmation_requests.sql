CREATE TABLE finance_confirmation_requests (
    family_id CHAR(36) NOT NULL,
    user_id CHAR(36) NOT NULL,
    request_key CHAR(36) NOT NULL,
    analysis_id CHAR(36) NOT NULL,
    request_intent JSON NOT NULL,
    scope_summary JSON NOT NULL,
    comparison JSON NULL,
    PRIMARY KEY (family_id, user_id, request_key),
    UNIQUE KEY (analysis_id),
    FOREIGN KEY (analysis_id) REFERENCES finance_analyses (id)
) ENGINE=InnoDB;
