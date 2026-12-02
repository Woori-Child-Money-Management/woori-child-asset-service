CREATE TABLE review_preferences (
    family_id CHAR(36) PRIMARY KEY,
    preference_id CHAR(36) NOT NULL,
    child_id CHAR(36) NOT NULL,
    guardian_id CHAR(36) NOT NULL,
    budget_krw BIGINT NOT NULL CHECK (budget_krw > 0)
) ENGINE=InnoDB;

CREATE TABLE review_preparations (
    event_id CHAR(36) PRIMARY KEY,
    preference_id CHAR(36) NOT NULL,
    child_id CHAR(36) NOT NULL,
    guardian_id CHAR(36) NOT NULL,
    budget_krw BIGINT NOT NULL,
    status VARCHAR(16) NOT NULL,
    review_id CHAR(36) UNIQUE,
    INDEX ix_review_preparation (status,event_id),
    FOREIGN KEY (event_id) REFERENCES review_events(id),
    FOREIGN KEY (review_id) REFERENCES plan_reviews(id)
) ENGINE=InnoDB;
