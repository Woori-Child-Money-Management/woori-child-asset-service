CREATE TABLE be2_initial_plan_confirmation_requests (
    family_id CHAR(36) NOT NULL,
    composition_ref CHAR(36) NOT NULL,
    guardian_id CHAR(36) NOT NULL,
    request_key CHAR(36) NOT NULL,
    replay_snapshot JSON NOT NULL,
    PRIMARY KEY (family_id, composition_ref, guardian_id, request_key),
    FOREIGN KEY (family_id) REFERENCES families (id),
    FOREIGN KEY (composition_ref) REFERENCES be2_initial_goal_drafts (id),
    FOREIGN KEY (guardian_id) REFERENCES users (id)
) ENGINE=InnoDB;
