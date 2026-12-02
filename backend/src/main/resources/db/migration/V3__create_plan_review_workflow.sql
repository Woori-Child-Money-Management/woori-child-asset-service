CREATE TABLE plan_reviews (
 id CHAR(36) PRIMARY KEY, event_id CHAR(36) NOT NULL, child_id CHAR(36) NOT NULL,
 plan_id CHAR(36) NOT NULL, base_revision_no INT NOT NULL, requested_by_user_id CHAR(36) NOT NULL,
 plan_snapshot JSON NOT NULL, status VARCHAR(20) NOT NULL, failure_code VARCHAR(50),
 created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6), completed_at DATETIME(6),
 worker_token CHAR(36), lease_until DATETIME(6),
 UNIQUE(event_id,child_id,plan_id,base_revision_no), INDEX(status,lease_until),
 FOREIGN KEY(event_id) REFERENCES review_events(id)
);
CREATE TABLE plan_review_options (
 id CHAR(36) PRIMARY KEY, review_id CHAR(36) NOT NULL, simulation_id CHAR(36) NOT NULL,
 comparison_no INT NOT NULL, active BOOLEAN NOT NULL DEFAULT TRUE, comparison_json JSON NOT NULL, explanation TEXT, evidence_json JSON,
 created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 UNIQUE(review_id,comparison_no), FOREIGN KEY(review_id) REFERENCES plan_reviews(id)
);
CREATE TABLE plan_change_approval_rounds (
 id CHAR(36) PRIMARY KEY, event_id CHAR(36) NOT NULL, option_id CHAR(36) NOT NULL,
 required_approver_ids JSON NOT NULL, finance_version VARCHAR(128) NOT NULL, status VARCHAR(20) NOT NULL,
 open_event_key CHAR(36) UNIQUE, first_confirmed_at DATETIME(6) NOT NULL, expires_at DATETIME(6) NOT NULL,
 closed_at DATETIME(6), FOREIGN KEY(event_id) REFERENCES review_events(id),
 FOREIGN KEY(option_id) REFERENCES plan_review_options(id)
);
CREATE TABLE plan_change_approvals (
 approval_round_id CHAR(36) NOT NULL,user_id CHAR(36) NOT NULL,approved_at DATETIME(6) NOT NULL,
 PRIMARY KEY(approval_round_id,user_id), FOREIGN KEY(approval_round_id) REFERENCES plan_change_approval_rounds(id)
);
CREATE TABLE plan_change_apply_requests (
 event_id CHAR(36) NOT NULL,user_id CHAR(36) NOT NULL,request_key_hash CHAR(64) NOT NULL,
 option_id CHAR(36) NOT NULL,approval_round_id CHAR(36) NOT NULL,recorded_at DATETIME(6) NOT NULL,
 PRIMARY KEY(event_id,user_id,request_key_hash), FOREIGN KEY(approval_round_id) REFERENCES plan_change_approval_rounds(id)
);
CREATE TABLE plan_change_history (
 id CHAR(36) PRIMARY KEY,event_id CHAR(36) NOT NULL UNIQUE,approval_round_id CHAR(36) NOT NULL,
 goal_id CHAR(36) NOT NULL,plan_id CHAR(36) NOT NULL, base_revision_no INT NOT NULL,new_revision_no INT NOT NULL,
 applied_at DATETIME(6) NOT NULL, comparison_json JSON NOT NULL, INDEX(goal_id,applied_at,id),
 FOREIGN KEY(event_id) REFERENCES review_events(id),FOREIGN KEY(approval_round_id) REFERENCES plan_change_approval_rounds(id)
);
