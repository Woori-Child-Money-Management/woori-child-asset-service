CREATE TABLE be2_initial_goal_drafts (
    id CHAR(36) PRIMARY KEY,
    family_id CHAR(36) NOT NULL,
    draft_snapshot JSON NOT NULL,
    FOREIGN KEY (family_id) REFERENCES families (id)
) ENGINE=InnoDB;

CREATE TABLE be2_initial_goal_requests (
    family_id CHAR(36) NOT NULL,
    guardian_id CHAR(36) NOT NULL,
    request_key CHAR(36) NOT NULL,
    replay_snapshot JSON NOT NULL,
    PRIMARY KEY (family_id, guardian_id, request_key),
    FOREIGN KEY (family_id) REFERENCES families (id)
) ENGINE=InnoDB;
