-- Initial schema for a database with no domain tables.

CREATE TABLE `users` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `email` VARCHAR(254) NOT NULL,
  `password_hash` VARCHAR(255) NULL,
  `display_name` VARCHAR(80) NOT NULL,
  `status` VARCHAR(20) NOT NULL,
  `created_at` DATETIME(6) NOT NULL
) ENGINE=InnoDB;

CREATE TABLE `families` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `created_at` DATETIME(6) NOT NULL
) ENGINE=InnoDB;

CREATE TABLE `family_members` (
  `family_id` CHAR(36) NOT NULL,
  `user_id` CHAR(36) NOT NULL,
  `role` VARCHAR(20) NOT NULL,
  `status` VARCHAR(20) NOT NULL,
  `joined_at` DATETIME(6) NOT NULL,
  `left_at` DATETIME(6) NULL,
  PRIMARY KEY (`family_id`, `user_id`)
) ENGINE=InnoDB;

CREATE TABLE `family_invitations` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `family_id` CHAR(36) NOT NULL,
  `inviter_user_id` CHAR(36) NOT NULL,
  `invitee_user_id` CHAR(36) NULL,
  `token_hash` CHAR(64) NOT NULL,
  `status` VARCHAR(20) NOT NULL,
  `expires_at` DATETIME(6) NOT NULL,
  `accepted_at` DATETIME(6) NULL,
  `created_at` DATETIME(6) NOT NULL
) ENGINE=InnoDB;

CREATE TABLE `finance_connections` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `user_id` CHAR(36) NOT NULL,
  `institution_code` VARCHAR(40) NOT NULL,
  `sector` VARCHAR(16) NOT NULL,
  `status` VARCHAR(20) NOT NULL,
  `connected_at` DATETIME(6) NOT NULL,
  `expires_at` DATETIME(6) NULL,
  `disconnected_at` DATETIME(6) NULL
) ENGINE=InnoDB;

CREATE TABLE `finance_consents` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `family_id` CHAR(36) NOT NULL,
  `user_id` CHAR(36) NOT NULL,
  `consent_type` VARCHAR(24) NOT NULL,
  `policy_version` VARCHAR(32) NOT NULL,
  `scope_snapshot` JSON NOT NULL,
  `granted_at` DATETIME(6) NOT NULL,
  `expires_at` DATETIME(6) NULL,
  `revoked_at` DATETIME(6) NULL
) ENGINE=InnoDB;

CREATE TABLE `finance_collection_runs` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `connection_id` CHAR(36) NOT NULL,
  `family_id` CHAR(36) NOT NULL,
  `date_from` DATE NOT NULL,
  `date_to` DATE NOT NULL,
  `status` VARCHAR(20) NOT NULL,
  `failure_code` VARCHAR(50) NULL,
  `started_at` DATETIME(6) NOT NULL,
  `completed_at` DATETIME(6) NULL
) ENGINE=InnoDB;

CREATE TABLE `finance_collection_months` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `run_id` CHAR(36) NOT NULL,
  `resource_type` VARCHAR(24) NOT NULL,
  `resource_key` VARCHAR(128) NOT NULL,
  `month_start` DATE NOT NULL,
  `status` VARCHAR(24) NOT NULL,
  `source_row_count` INT NULL,
  `is_page_complete` BOOLEAN NOT NULL,
  `failure_code` VARCHAR(50) NULL
) ENGINE=InnoDB;

CREATE TABLE `bank_accounts` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `connection_id` CHAR(36) NOT NULL,
  `source_account_key` VARCHAR(128) NOT NULL,
  `display_label` VARCHAR(80) NULL,
  `currency_code` CHAR(3) NOT NULL
) ENGINE=InnoDB;

CREATE TABLE `bank_transactions` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `account_id` CHAR(36) NOT NULL,
  `source_transaction_key` VARCHAR(128) NOT NULL,
  `transaction_date` DATE NOT NULL,
  `transaction_at` DATETIME(6) NULL,
  `direction` VARCHAR(8) NOT NULL,
  `transaction_type` VARCHAR(24) NOT NULL,
  `transaction_method` VARCHAR(24) NULL,
  `currency_code` CHAR(3) NOT NULL,
  `amount_krw` BIGINT NULL,
  `original_fx_amount` DECIMAL(23,6) NULL,
  `balance_after_krw` BIGINT NULL,
  `original_memo` VARCHAR(255) NULL,
  `normalized_memo` VARCHAR(255) NULL,
  `counterparty_account_key` VARCHAR(128) NULL,
  `source_original_key` VARCHAR(128) NULL,
  `card_billing_hint` VARCHAR(128) NULL
) ENGINE=InnoDB;

CREATE TABLE `cards` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `connection_id` CHAR(36) NOT NULL,
  `source_card_key` VARCHAR(128) NOT NULL,
  `display_label` VARCHAR(80) NULL
) ENGINE=InnoDB;

CREATE TABLE `card_statements` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `card_id` CHAR(36) NOT NULL,
  `source_statement_key` VARCHAR(128) NOT NULL,
  `billing_month` DATE NOT NULL,
  `billed_total_krw` BIGINT NULL,
  `payment_account_hint` VARCHAR(128) NULL
) ENGINE=InnoDB;

CREATE TABLE `card_statement_items` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `statement_id` CHAR(36) NOT NULL,
  `source_item_key` VARCHAR(128) NOT NULL,
  `source_approval_key` VARCHAR(128) NULL,
  `source_original_item_key` VARCHAR(128) NULL,
  `merchant_name` VARCHAR(160) NULL,
  `used_on` DATE NULL,
  `currency_code` CHAR(3) NOT NULL,
  `billed_amount_krw` BIGINT NULL,
  `original_purchase_amount_krw` BIGINT NULL,
  `original_fx_amount` DECIMAL(23,6) NULL,
  `installment_no` INT NULL,
  `installment_count` INT NULL,
  `adjustment_type` VARCHAR(24) NULL,
  `adjustment_included_in_amount` BOOLEAN NULL
) ENGINE=InnoDB;

CREATE TABLE `children` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `family_id` CHAR(36) NOT NULL,
  `display_name` VARCHAR(80) NOT NULL,
  `birth_date` DATE NOT NULL,
  `created_at` DATETIME(6) NOT NULL
) ENGINE=InnoDB;

CREATE TABLE `goals` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `child_id` CHAR(36) NOT NULL,
  `title` VARCHAR(30) NOT NULL,
  `target_amount_krw` BIGINT NOT NULL,
  `target_date` DATE NOT NULL,
  `monthly_budget_krw` BIGINT NOT NULL,
  `status` VARCHAR(16) NOT NULL,
  `active_child_id` CHAR(36) NULL,
  `created_at` DATETIME(6) NOT NULL,
  `updated_at` DATETIME(6) NOT NULL
) ENGINE=InnoDB;

CREATE TABLE `finance_analysis_scopes` (
  `family_id` CHAR(36) NOT NULL,
  `scope_key` CHAR(64) NOT NULL,
  `scope_snapshot` JSON NOT NULL,
  `calculation_version` VARCHAR(32) NOT NULL,
  `created_at` DATETIME(6) NOT NULL,
  PRIMARY KEY (`family_id`, `scope_key`)
) ENGINE=InnoDB;

CREATE TABLE `finance_analyses` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `family_id` CHAR(36) NOT NULL,
  `scope_key` CHAR(64) NOT NULL,
  `analysis_months` JSON NOT NULL,
  `availability_code` VARCHAR(16) NOT NULL,
  `status` VARCHAR(16) NOT NULL,
  `monthly_avg_income_krw` BIGINT NOT NULL,
  `monthly_avg_fixed_expense_krw` BIGINT NOT NULL,
  `monthly_available_krw` BIGINT NOT NULL,
  `is_initial_baseline` BOOLEAN NOT NULL,
  `initial_baseline_family_id` CHAR(36) NULL,
  `confirmed_by_user_id` CHAR(36) NOT NULL,
  `confirmed_at` DATETIME(6) NOT NULL
) ENGINE=InnoDB;

CREATE TABLE `finance_analysis_decisions` (
  `analysis_id` CHAR(36) NOT NULL,
  `source_item_key` CHAR(64) NOT NULL,
  `review_group_key` VARCHAR(80) NULL,
  `month_start` DATE NOT NULL,
  `category` VARCHAR(24) NOT NULL,
  `is_included` BOOLEAN NOT NULL,
  `applied_amount_krw` BIGINT NULL,
  `reason_code` VARCHAR(40) NULL,
  PRIMARY KEY (`analysis_id`, `source_item_key`)
) ENGINE=InnoDB;

CREATE TABLE `finance_monthly_values` (
  `family_id` CHAR(36) NOT NULL,
  `scope_key` CHAR(64) NOT NULL,
  `month_start` DATE NOT NULL,
  `total_income_krw` BIGINT NOT NULL,
  `total_fixed_expense_krw` BIGINT NOT NULL,
  `available_krw` BIGINT NOT NULL,
  `status` VARCHAR(16) NOT NULL,
  `confirmed_at` DATETIME(6) NOT NULL,
  PRIMARY KEY (`family_id`, `scope_key`, `month_start`)
) ENGINE=InnoDB;

CREATE TABLE `risk_preferences` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `user_id` CHAR(36) NOT NULL,
  `revision_no` INT NOT NULL,
  `investor_type` VARCHAR(24) NOT NULL,
  `preferences` JSON NOT NULL,
  `created_at` DATETIME(6) NOT NULL,
  `income_stability_score` SMALLINT,
  `preference_type` VARCHAR(24),
  UNIQUE KEY (`user_id`, `revision_no`)
) ENGINE=InnoDB;

CREATE TABLE `products` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `product_code` VARCHAR(50) NOT NULL,
  `name` VARCHAR(120) NOT NULL,
  `provider_name` VARCHAR(100) NOT NULL,
  `category` VARCHAR(24) NOT NULL,
  `description` TEXT NULL,
  `preferential_terms` TEXT NULL,
  `status` VARCHAR(16) NOT NULL,
  `asset_class` VARCHAR(24),
  `eligibility_rule` JSON,
  `sale_available` BOOLEAN,
  `terms_as_of` DATE,
  `source_url` TEXT,
  `source_verified` BOOLEAN NOT NULL DEFAULT FALSE,
  `catalog_version` VARCHAR(40),
  `source_attributes` JSON,
  UNIQUE KEY (`provider_name`, `product_code`),
  KEY (`asset_class`, `status`, `sale_available`)
) ENGINE=InnoDB;

CREATE TABLE `product_options` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `product_id` CHAR(36) NOT NULL,
  `option_code` VARCHAR(50) NOT NULL,
  `min_monthly_krw` BIGINT NULL,
  `max_monthly_krw` BIGINT NULL,
  `min_term_months` INT NULL,
  `max_term_months` INT NULL,
  `redemption_days` INT NULL,
  `eligibility_rules` JSON NOT NULL,
  `return_scenario_rules` JSON NOT NULL,
  `status` VARCHAR(16) NOT NULL,
  `payment_type` VARCHAR(16),
  `term_months` INT,
  `payment_term_months` INT,
  `min_initial_amount` BIGINT,
  `min_additional_amount` BIGINT,
  `max_total_krw` BIGINT,
  `base_annual_rate` DECIMAL(12,8),
  `max_preferred_rate` DECIMAL(12,8),
  `preferred_rate_condition` JSON,
  `payment_cycle` VARCHAR(20),
  `payment_changeable` BOOLEAN,
  `payment_suspendable` BOOLEAN,
  `additional_payment_allowed` BOOLEAN,
  `payment_condition_rules` JSON,
  `field_provenance` JSON,
  `option_condition_overrides` JSON,
  UNIQUE KEY (`product_id`, `option_code`)
) ENGINE=InnoDB;

CREATE TABLE `recommendation_runs` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `family_id` CHAR(36) NOT NULL,
  `requested_by_user_id` CHAR(36) NOT NULL,
  `draft_key` CHAR(36) NOT NULL,
  `confirmed_analysis_id` CHAR(36) NOT NULL,
  `risk_preference_id` CHAR(36) NOT NULL,
  `target_input_snapshot` JSON NOT NULL,
  `status` VARCHAR(20) NOT NULL,
  `created_at` DATETIME(6) NOT NULL,
  `policy_version_id` CHAR(36),
  `catalog_version` VARCHAR(40),
  `mode` VARCHAR(8),
  `insurance_opt_in` BOOLEAN,
  `insurance_risk_acknowledged` BOOLEAN,
  `insurance_acknowledged_at` DATETIME(6),
  `insurance_notice_version` VARCHAR(40),
  `monthly_budget_krw` BIGINT,
  `unallocated_krw` BIGINT,
  `catalog_snapshot` JSON,
  `allocation_snapshot` JSON,
  `product_scores` JSON,
  `result_summary` JSON,
  `household_budget_snapshot` JSON,
  `input_hash` CHAR(64),
  `expires_at` DATETIME(6),
  KEY (`family_id`, `draft_key`, `created_at`),
  KEY (`input_hash`)
) ENGINE=InnoDB;

CREATE TABLE `recommendation_candidates` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `run_id` CHAR(36) NOT NULL,
  `rank_no` INT NOT NULL,
  `score_details` JSON NULL,
  `candidate_key` CHAR(64),
  `score` DECIMAL(12,6),
  `expected_amount_krw` BIGINT,
  `pessimistic_amount_krw` BIGINT,
  `optimistic_amount_krw` BIGINT,
  `warnings_json` JSON,
  `recommendation_reasons` JSON,
  UNIQUE KEY (`run_id`, `rank_no`),
  UNIQUE KEY (`run_id`, `candidate_key`)
) ENGINE=InnoDB;

CREATE TABLE `recommendation_candidate_items` (
  `candidate_id` CHAR(36) NOT NULL,
  `product_option_id` CHAR(36) NOT NULL,
  `proposed_monthly_krw` BIGINT NOT NULL,
  `term_months` INT NULL,
  `option_snapshot` JSON NOT NULL,
  `forecast_snapshot` JSON,
  `product_score_snapshot` JSON,
  PRIMARY KEY (`candidate_id`, `product_option_id`)
) ENGINE=InnoDB;

CREATE TABLE `plan_simulations` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `calculation_type` VARCHAR(16) NOT NULL,
  `candidate_id` CHAR(36) NULL,
  `base_plan_id` CHAR(36) NULL,
  `base_revision_no` INT NULL,
  `target_amount_krw` BIGINT NOT NULL,
  `target_date` DATE NOT NULL,
  `budget_krw` BIGINT NOT NULL,
  `allocated_krw` BIGINT NOT NULL,
  `unallocated_krw` BIGINT NOT NULL,
  `remaining_cut_krw` BIGINT NULL,
  `expected_amount_krw` BIGINT NULL,
  `shortfall_krw` BIGINT NULL,
  `status` VARCHAR(20) NOT NULL,
  `can_confirm` BOOLEAN NOT NULL,
  `violations` JSON NOT NULL,
  `allocation_snapshot` JSON NOT NULL,
  `scenario_snapshot` JSON NULL,
  `created_at` DATETIME(6) NOT NULL,
  `valid_until` DATETIME(6) NULL,
  `run_id` CHAR(36),
  `policy_version_id` CHAR(36),
  `catalog_version` VARCHAR(40),
  `risk_preference_id` CHAR(36),
  `requested_by_user_id` CHAR(36),
  `input_snapshot` JSON,
  `input_hash` CHAR(64),
  `household_budget_snapshot` JSON,
  `forecast_basis` VARCHAR(24),
  `registered_assets_krw` BIGINT,
  `secured_maturity_amount_krw` BIGINT,
  `warnings_json` JSON
) ENGINE=InnoDB;

CREATE TABLE `initial_plan_intents` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `family_id` CHAR(36) NOT NULL,
  `draft_key` CHAR(36) NOT NULL,
  `revision_no` INT NOT NULL,
  `existing_child_id` CHAR(36) NULL,
  `simulation_id` CHAR(36) NOT NULL,
  `child_goal_snapshot` JSON NOT NULL,
  `required_approver_ids` JSON NOT NULL,
  `status` VARCHAR(20) NOT NULL,
  `open_draft_key` CHAR(36) NULL,
  `applied_draft_key` CHAR(36) NULL,
  `first_confirmed_at` DATETIME(6) NULL,
  `expires_at` DATETIME(6) NULL,
  `confirmed_plan_id` CHAR(36) NULL,
  `created_at` DATETIME(6) NOT NULL
) ENGINE=InnoDB;

CREATE TABLE `initial_plan_confirmations` (
  `intent_id` CHAR(36) NOT NULL,
  `user_id` CHAR(36) NOT NULL,
  `confirmed_at` DATETIME(6) NOT NULL,
  PRIMARY KEY (`intent_id`, `user_id`)
) ENGINE=InnoDB;

CREATE TABLE `plans` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `goal_id` CHAR(36) NOT NULL,
  `created_at` DATETIME(6) NOT NULL
) ENGINE=InnoDB;

CREATE TABLE `plan_revisions` (
  `plan_id` CHAR(36) NOT NULL,
  `revision_no` INT NOT NULL,
  `simulation_id` CHAR(36) NOT NULL,
  `is_current` BOOLEAN NOT NULL,
  `current_plan_key` CHAR(36) NULL,
  `monthly_contribution_krw` BIGINT NOT NULL,
  `target_amount_krw` BIGINT NOT NULL,
  `target_date` DATE NOT NULL,
  `expected_amount_krw` BIGINT NULL,
  `shortfall_krw` BIGINT NULL,
  `surplus_krw` BIGINT NULL,
  `achievement_rate` DECIMAL(14,6) NULL,
  `confirmed_at` DATETIME(6) NOT NULL,
  `budget_snapshot_krw` BIGINT,
  `unallocated_krw` BIGINT,
  `policy_version_id` CHAR(36),
  `catalog_version` VARCHAR(40),
  `forecast_assumptions` JSON,
  `household_budget_snapshot` JSON,
  `registered_assets_krw` BIGINT,
  `secured_maturity_amount_krw` BIGINT,
  `secured_maturity_snapshot` JSON,
  `confirmed_by_user_id` CHAR(36),
  `save_request_key` VARCHAR(128),
  `save_request_hash` CHAR(64),
  UNIQUE KEY (`current_plan_key`),
  UNIQUE KEY (`plan_id`, `save_request_key`),
  PRIMARY KEY (`plan_id`, `revision_no`)
) ENGINE=InnoDB;

CREATE TABLE `plan_revision_items` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `plan_id` CHAR(36) NOT NULL,
  `revision_no` INT NOT NULL,
  `product_option_id` CHAR(36) NOT NULL,
  `position_no` INT NOT NULL,
  `monthly_amount_krw` BIGINT NOT NULL,
  `term_months` INT NULL,
  `option_snapshot` JSON NOT NULL,
  `mock_contract_key` VARCHAR(128) NULL,
  `origin_item_id` CHAR(36),
  `replaces_item_id` CHAR(36),
  `payment_months` INT,
  `item_status` VARCHAR(16),
  `expected_receipt_krw` BIGINT,
  `forecast_snapshot` JSON,
  UNIQUE KEY (`plan_id`, `revision_no`, `product_option_id`),
  UNIQUE KEY (`plan_id`, `revision_no`, `position_no`)
) ENGINE=InnoDB;

CREATE TABLE `notification_devices` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `user_id` CHAR(36) NOT NULL,
  `token_hash` CHAR(64) NOT NULL,
  `encrypted_token` VARBINARY(1024) NOT NULL,
  `registered_at` DATETIME(6) NOT NULL,
  `disabled_at` DATETIME(6) NULL
) ENGINE=InnoDB;

CREATE TABLE `review_events` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `family_id` CHAR(36) NOT NULL,
  `scope_key` CHAR(64) NOT NULL,
  `baseline_analysis_id` CHAR(36) NOT NULL,
  `direction` VARCHAR(10) NOT NULL,
  `streak_start_month` DATE NOT NULL,
  `detected_month` DATE NOT NULL,
  `status` VARCHAR(20) NOT NULL,
  `created_at` DATETIME(6) NOT NULL,
  `closed_by_user_id` CHAR(36) NULL,
  `closed_at` DATETIME(6) NULL
) ENGINE=InnoDB;

CREATE TABLE `push_deliveries` (
  `event_id` CHAR(36) PRIMARY KEY NOT NULL,
  `device_id` CHAR(36) NULL,
  `status` VARCHAR(28) NOT NULL,
  `attempt_count` INT NOT NULL,
  `provider_request_id` VARCHAR(128) NULL,
  `last_attempted_at` DATETIME(6) NULL,
  `updated_at` DATETIME(6) NOT NULL
) ENGINE=InnoDB;

CREATE TABLE `plan_reviews` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `event_id` CHAR(36) NOT NULL,
  `plan_id` CHAR(36) NOT NULL,
  `base_revision_no` INT NOT NULL,
  `requested_by_user_id` CHAR(36) NOT NULL,
  `status` VARCHAR(20) NOT NULL,
  `failure_code` VARCHAR(50) NULL,
  `created_at` DATETIME(6) NOT NULL,
  `completed_at` DATETIME(6) NULL
) ENGINE=InnoDB;

CREATE TABLE `plan_review_options` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `review_id` CHAR(36) NOT NULL,
  `simulation_id` CHAR(36) NOT NULL,
  `comparison_no` INT NOT NULL,
  `explanation` TEXT NULL,
  `created_at` DATETIME(6) NOT NULL
) ENGINE=InnoDB;

CREATE TABLE `plan_change_approval_rounds` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `event_id` CHAR(36) NOT NULL,
  `option_id` CHAR(36) NOT NULL,
  `required_approver_ids` JSON NOT NULL,
  `status` VARCHAR(20) NOT NULL,
  `open_event_key` CHAR(36) NULL,
  `first_confirmed_at` DATETIME(6) NOT NULL,
  `expires_at` DATETIME(6) NOT NULL,
  `closed_at` DATETIME(6) NULL
) ENGINE=InnoDB;

CREATE TABLE `plan_change_approvals` (
  `approval_round_id` CHAR(36) NOT NULL,
  `user_id` CHAR(36) NOT NULL,
  `approved_at` DATETIME(6) NOT NULL,
  PRIMARY KEY (`approval_round_id`, `user_id`)
) ENGINE=InnoDB;

CREATE TABLE `plan_change_apply_requests` (
  `event_id` CHAR(36) NOT NULL,
  `user_id` CHAR(36) NOT NULL,
  `request_key_hash` CHAR(64) NOT NULL,
  `option_id` CHAR(36) NOT NULL,
  `approval_round_id` CHAR(36) NOT NULL,
  `recorded_at` DATETIME(6) NOT NULL,
  PRIMARY KEY (`event_id`, `user_id`, `request_key_hash`)
) ENGINE=InnoDB;

CREATE TABLE `plan_change_history` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `event_id` CHAR(36) NOT NULL,
  `approval_round_id` CHAR(36) NOT NULL,
  `plan_id` CHAR(36) NOT NULL,
  `base_revision_no` INT NOT NULL,
  `new_revision_no` INT NOT NULL,
  `applied_at` DATETIME(6) NOT NULL
) ENGINE=InnoDB;

CREATE TABLE `cash_terms` (
  `product_id` CHAR(36) PRIMARY KEY NOT NULL,
  `min_amount` BIGINT,
  `max_amount` BIGINT,
  `principal_guaranteed` BOOLEAN,
  `deposit_protected` BOOLEAN,
  `deposit_protection_rule` JSON,
  `base_rate` DECIMAL(12,8),
  `max_preferred_rate` DECIMAL(12,8),
  `preferred_rate_condition` JSON,
  `balance_rate_tiers` JSON,
  `interest_payment_cycle` VARCHAR(20),
  `interest_calculation_type` VARCHAR(30),
  `tax_rule` JSON,
  `payment_changeable` BOOLEAN,
  `payment_suspendable` BOOLEAN,
  `additional_payment_allowed` BOOLEAN,
  `partial_withdrawal_allowed` BOOLEAN,
  `full_withdrawal_allowed` BOOLEAN,
  `settlement_days` INT,
  `withdrawal_rule` JSON
) ENGINE=InnoDB;

CREATE TABLE `deposit_savings_terms` (
  `product_id` CHAR(36) PRIMARY KEY NOT NULL,
  `principal_guaranteed` BOOLEAN,
  `deposit_protected` BOOLEAN,
  `deposit_protection_rule` JSON,
  `interest_calculation_type` VARCHAR(30),
  `interest_payment_type` VARCHAR(30),
  `tax_rule` JSON,
  `partial_withdrawal_allowed` BOOLEAN,
  `early_termination_allowed` BOOLEAN,
  `early_termination_rate_rule` JSON,
  `settlement_days` INT
) ENGINE=InnoDB;

CREATE TABLE `fund_terms` (
  `product_id` CHAR(36) PRIMARY KEY NOT NULL,
  `fund_code` VARCHAR(50),
  `fund_type` VARCHAR(32),
  `fund_class` VARCHAR(20),
  `asset_manager` VARCHAR(100),
  `inception_date` DATE,
  `risk_grade` SMALLINT,
  `installment_available` BOOLEAN,
  `return_1y` DECIMAL(12,8),
  `return_3y` DECIMAL(12,8),
  `return_5y` DECIMAL(12,8),
  `return_as_of` DATE,
  `annual_management_fee` DECIMAL(12,8),
  `total_expense_ratio` DECIMAL(12,8),
  `synthetic_expense_ratio` DECIMAL(12,8),
  `front_end_fee` DECIMAL(12,8),
  `back_end_fee` DECIMAL(12,8),
  `redemption_fee_rule` JSON,
  `tax_rule` JSON,
  `partial_redemption_allowed` BOOLEAN,
  `full_redemption_allowed` BOOLEAN,
  `settlement_days` INT,
  `settlement_days_after_cutoff` INT,
  `redemption_restriction` JSON,
  `historical_returns` JSON,
  `fund_attributes` JSON,
  `return_assumptions` JSON
) ENGINE=InnoDB;

CREATE TABLE `fund_total_return_indices` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `product_id` CHAR(36) NOT NULL,
  `series_version` VARCHAR(40) NOT NULL,
  `month_end` DATE NOT NULL,
  `index_value` DECIMAL(24,10) NOT NULL,
  `source_url` TEXT,
  `as_of` DATE NOT NULL,
  `dividends_reinvested` BOOLEAN NOT NULL,
  `costs_included` BOOLEAN NOT NULL,
  UNIQUE KEY (`product_id`, `series_version`, `month_end`)
) ENGINE=InnoDB;

CREATE TABLE `insurance_terms` (
  `product_id` CHAR(36) PRIMARY KEY NOT NULL,
  `insurance_type` VARCHAR(32),
  `currency_code` CHAR(3),
  `is_variable` BOOLEAN,
  `payout_type` VARCHAR(20),
  `eligible_age_range` JSON,
  `contract_eligibility_rule` JSON,
  `sales_channel` VARCHAR(40),
  `maturity_payout_rule` JSON,
  `deposit_protected` BOOLEAN,
  `deposit_protection_rule` JSON,
  `minimum_guaranteed_rate` DECIMAL(12,8),
  `average_declared_rate` DECIMAL(12,8),
  `declared_rate` DECIMAL(12,8),
  `rate_as_of` DATE,
  `expense_rule` JSON,
  `tax_rule` JSON,
  `partial_withdrawal_allowed` BOOLEAN,
  `early_termination_allowed` BOOLEAN,
  `settlement_days` INT,
  `withdrawal_penalty` JSON
) ENGINE=InnoDB;

CREATE TABLE `insurance_refund_quotes` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `product_option_id` CHAR(36) NOT NULL,
  `quote_version` VARCHAR(40) NOT NULL,
  `as_of` DATE NOT NULL,
  `monthly_premium_krw` BIGINT NOT NULL,
  `insured_age` SMALLINT NOT NULL,
  `contract_condition_snapshot` JSON NOT NULL,
  `premium_schedule` JSON NOT NULL,
  `premium_term_months` INT NOT NULL,
  `contract_term_months` INT NOT NULL,
  `contract_start_date` DATE NOT NULL,
  `maturity_date` DATE NOT NULL,
  `condition_hash` CHAR(64) NOT NULL,
  `source_url` TEXT,
  `data_mode` VARCHAR(12) NOT NULL,
  UNIQUE KEY (`product_option_id`, `quote_version`, `condition_hash`)
) ENGINE=InnoDB;

CREATE TABLE `insurance_refund_values` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `quote_id` CHAR(36) NOT NULL,
  `elapsed_months` INT NOT NULL,
  `refund_date` DATE NOT NULL,
  `available_on` DATE NOT NULL,
  `payout_type` VARCHAR(16) NOT NULL,
  `scenario` VARCHAR(16) NOT NULL,
  `payout_key` VARCHAR(80) NOT NULL,
  `refund_amount_krw` BIGINT NOT NULL,
  `guaranteed` BOOLEAN NOT NULL,
  `applied_rate` DECIMAL(12,8),
  `tax_included` BOOLEAN NOT NULL,
  `fee_included` BOOLEAN NOT NULL,
  `remaining_tax_krw` BIGINT,
  `remaining_fee_krw` BIGINT,
  `liquidity_conditions` JSON,
  UNIQUE KEY (`quote_id`, `payout_type`, `refund_date`, `scenario`, `payout_key`)
) ENGINE=InnoDB;

CREATE TABLE `recommendation_policy_versions` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `version_code` VARCHAR(40) NOT NULL UNIQUE,
  `config_json` JSON NOT NULL,
  `config_hash` CHAR(64) NOT NULL,
  `created_at` DATETIME(6) NOT NULL
) ENGINE=InnoDB;

CREATE TABLE `plan_holdings` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `plan_item_id` CHAR(36) NOT NULL UNIQUE,
  `status` VARCHAR(24) NOT NULL,
  `mock_account_ref` CHAR(36),
  `mock_instruction_ref` CHAR(36),
  `mock_contract_ref` VARCHAR(128),
  `actual_state_snapshot` JSON,
  `actual_state_as_of` DATETIME(6),
  `monthly_obligation_krw` BIGINT,
  `remaining_premium_term_months` INT,
  `next_due_date` DATE,
  `payout_date` DATE,
  `current_refund_krw` BIGINT,
  `updated_at` DATETIME(6) NOT NULL
) ENGINE=InnoDB;

CREATE TABLE `banking_operations` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `holding_id` CHAR(36) NOT NULL,
  `operation_type` VARCHAR(24) NOT NULL,
  `status` VARCHAR(12) NOT NULL,
  `request_key` CHAR(36) NOT NULL UNIQUE,
  `request_hash` CHAR(64) NOT NULL,
  `request_snapshot` JSON NOT NULL,
  `result_snapshot` JSON,
  `error_code` VARCHAR(40),
  `created_at` DATETIME(6) NOT NULL,
  `updated_at` DATETIME(6) NOT NULL,
  KEY (`holding_id`, `created_at`),
  KEY (`status`, `updated_at`)
) ENGINE=InnoDB;

CREATE TABLE `goal_maturity_receipts` (
  `id` CHAR(36) PRIMARY KEY NOT NULL,
  `goal_id` CHAR(36) NOT NULL,
  `holding_id` CHAR(36) NOT NULL,
  `mock_settlement_ref` VARCHAR(128) NOT NULL UNIQUE,
  `received_amount_krw` BIGINT NOT NULL,
  `received_at` DATETIME(6) NOT NULL,
  `recorded_at` DATETIME(6) NOT NULL,
  KEY (`goal_id`, `received_at`)
) ENGINE=InnoDB;

ALTER TABLE `family_members` ADD FOREIGN KEY (`family_id`) REFERENCES `families` (`id`);

ALTER TABLE `family_members` ADD FOREIGN KEY (`user_id`) REFERENCES `users` (`id`);

ALTER TABLE `family_invitations` ADD FOREIGN KEY (`family_id`) REFERENCES `families` (`id`);

ALTER TABLE `family_invitations` ADD FOREIGN KEY (`inviter_user_id`) REFERENCES `users` (`id`);

ALTER TABLE `family_invitations` ADD FOREIGN KEY (`invitee_user_id`) REFERENCES `users` (`id`);

ALTER TABLE `finance_connections` ADD FOREIGN KEY (`user_id`) REFERENCES `users` (`id`);

ALTER TABLE `finance_consents` ADD FOREIGN KEY (`family_id`) REFERENCES `families` (`id`);

ALTER TABLE `finance_consents` ADD FOREIGN KEY (`user_id`) REFERENCES `users` (`id`);

ALTER TABLE `finance_collection_runs` ADD FOREIGN KEY (`connection_id`) REFERENCES `finance_connections` (`id`);

ALTER TABLE `finance_collection_runs` ADD FOREIGN KEY (`family_id`) REFERENCES `families` (`id`);

ALTER TABLE `finance_collection_months` ADD FOREIGN KEY (`run_id`) REFERENCES `finance_collection_runs` (`id`);

ALTER TABLE `bank_accounts` ADD FOREIGN KEY (`connection_id`) REFERENCES `finance_connections` (`id`);

ALTER TABLE `bank_transactions` ADD FOREIGN KEY (`account_id`) REFERENCES `bank_accounts` (`id`);

ALTER TABLE `cards` ADD FOREIGN KEY (`connection_id`) REFERENCES `finance_connections` (`id`);

ALTER TABLE `card_statements` ADD FOREIGN KEY (`card_id`) REFERENCES `cards` (`id`);

ALTER TABLE `card_statement_items` ADD FOREIGN KEY (`statement_id`) REFERENCES `card_statements` (`id`);

ALTER TABLE `children` ADD FOREIGN KEY (`family_id`) REFERENCES `families` (`id`);

ALTER TABLE `goals` ADD FOREIGN KEY (`child_id`) REFERENCES `children` (`id`);

ALTER TABLE `finance_analysis_scopes` ADD FOREIGN KEY (`family_id`) REFERENCES `families` (`id`);

ALTER TABLE `finance_analyses` ADD FOREIGN KEY (`family_id`, `scope_key`) REFERENCES `finance_analysis_scopes` (`family_id`, `scope_key`);

ALTER TABLE `finance_analyses` ADD FOREIGN KEY (`confirmed_by_user_id`) REFERENCES `users` (`id`);

ALTER TABLE `finance_analysis_decisions` ADD FOREIGN KEY (`analysis_id`) REFERENCES `finance_analyses` (`id`);

ALTER TABLE `finance_monthly_values` ADD FOREIGN KEY (`family_id`, `scope_key`) REFERENCES `finance_analysis_scopes` (`family_id`, `scope_key`);

ALTER TABLE `risk_preferences` ADD FOREIGN KEY (`user_id`) REFERENCES `users` (`id`);

ALTER TABLE `product_options` ADD FOREIGN KEY (`product_id`) REFERENCES `products` (`id`);

ALTER TABLE `recommendation_runs` ADD FOREIGN KEY (`family_id`) REFERENCES `families` (`id`);

ALTER TABLE `recommendation_runs` ADD FOREIGN KEY (`requested_by_user_id`) REFERENCES `users` (`id`);

ALTER TABLE `recommendation_runs` ADD FOREIGN KEY (`confirmed_analysis_id`) REFERENCES `finance_analyses` (`id`);

ALTER TABLE `recommendation_runs` ADD FOREIGN KEY (`risk_preference_id`) REFERENCES `risk_preferences` (`id`);

ALTER TABLE `recommendation_candidates` ADD FOREIGN KEY (`run_id`) REFERENCES `recommendation_runs` (`id`);

ALTER TABLE `recommendation_candidate_items` ADD FOREIGN KEY (`candidate_id`) REFERENCES `recommendation_candidates` (`id`);

ALTER TABLE `recommendation_candidate_items` ADD FOREIGN KEY (`product_option_id`) REFERENCES `product_options` (`id`);

ALTER TABLE `plan_simulations` ADD FOREIGN KEY (`base_plan_id`, `base_revision_no`) REFERENCES `plan_revisions` (`plan_id`, `revision_no`);

ALTER TABLE `plan_simulations` ADD FOREIGN KEY (`candidate_id`) REFERENCES `recommendation_candidates` (`id`);

ALTER TABLE `initial_plan_intents` ADD FOREIGN KEY (`family_id`) REFERENCES `families` (`id`);

ALTER TABLE `initial_plan_intents` ADD FOREIGN KEY (`existing_child_id`) REFERENCES `children` (`id`);

ALTER TABLE `initial_plan_intents` ADD FOREIGN KEY (`simulation_id`) REFERENCES `plan_simulations` (`id`);

ALTER TABLE `initial_plan_intents` ADD FOREIGN KEY (`confirmed_plan_id`) REFERENCES `plans` (`id`);

ALTER TABLE `initial_plan_confirmations` ADD FOREIGN KEY (`intent_id`) REFERENCES `initial_plan_intents` (`id`);

ALTER TABLE `initial_plan_confirmations` ADD FOREIGN KEY (`user_id`) REFERENCES `users` (`id`);

ALTER TABLE `plans` ADD FOREIGN KEY (`goal_id`) REFERENCES `goals` (`id`);

ALTER TABLE `plan_revisions` ADD FOREIGN KEY (`plan_id`) REFERENCES `plans` (`id`);

ALTER TABLE `plan_revisions` ADD FOREIGN KEY (`simulation_id`) REFERENCES `plan_simulations` (`id`);

ALTER TABLE `plan_revision_items` ADD FOREIGN KEY (`plan_id`, `revision_no`) REFERENCES `plan_revisions` (`plan_id`, `revision_no`);

ALTER TABLE `plan_revision_items` ADD FOREIGN KEY (`product_option_id`) REFERENCES `product_options` (`id`);

ALTER TABLE `notification_devices` ADD FOREIGN KEY (`user_id`) REFERENCES `users` (`id`);

ALTER TABLE `review_events` ADD FOREIGN KEY (`family_id`, `scope_key`) REFERENCES `finance_analysis_scopes` (`family_id`, `scope_key`);

ALTER TABLE `review_events` ADD FOREIGN KEY (`baseline_analysis_id`) REFERENCES `finance_analyses` (`id`);

ALTER TABLE `review_events` ADD FOREIGN KEY (`closed_by_user_id`) REFERENCES `users` (`id`);

ALTER TABLE `push_deliveries` ADD FOREIGN KEY (`event_id`) REFERENCES `review_events` (`id`);

ALTER TABLE `push_deliveries` ADD FOREIGN KEY (`device_id`) REFERENCES `notification_devices` (`id`);

ALTER TABLE `plan_reviews` ADD FOREIGN KEY (`plan_id`, `base_revision_no`) REFERENCES `plan_revisions` (`plan_id`, `revision_no`);

ALTER TABLE `plan_reviews` ADD FOREIGN KEY (`event_id`) REFERENCES `review_events` (`id`);

ALTER TABLE `plan_reviews` ADD FOREIGN KEY (`requested_by_user_id`) REFERENCES `users` (`id`);

ALTER TABLE `plan_review_options` ADD FOREIGN KEY (`review_id`) REFERENCES `plan_reviews` (`id`);

ALTER TABLE `plan_review_options` ADD FOREIGN KEY (`simulation_id`) REFERENCES `plan_simulations` (`id`);

ALTER TABLE `plan_change_approval_rounds` ADD FOREIGN KEY (`event_id`) REFERENCES `review_events` (`id`);

ALTER TABLE `plan_change_approval_rounds` ADD FOREIGN KEY (`option_id`) REFERENCES `plan_review_options` (`id`);

ALTER TABLE `plan_change_approvals` ADD FOREIGN KEY (`approval_round_id`) REFERENCES `plan_change_approval_rounds` (`id`);

ALTER TABLE `plan_change_approvals` ADD FOREIGN KEY (`user_id`) REFERENCES `users` (`id`);

ALTER TABLE `plan_change_apply_requests` ADD FOREIGN KEY (`event_id`) REFERENCES `review_events` (`id`);

ALTER TABLE `plan_change_apply_requests` ADD FOREIGN KEY (`user_id`) REFERENCES `users` (`id`);

ALTER TABLE `plan_change_apply_requests` ADD FOREIGN KEY (`option_id`) REFERENCES `plan_review_options` (`id`);

ALTER TABLE `plan_change_apply_requests` ADD FOREIGN KEY (`approval_round_id`) REFERENCES `plan_change_approval_rounds` (`id`);

ALTER TABLE `plan_change_history` ADD FOREIGN KEY (`plan_id`, `base_revision_no`) REFERENCES `plan_revisions` (`plan_id`, `revision_no`);

ALTER TABLE `plan_change_history` ADD FOREIGN KEY (`plan_id`, `new_revision_no`) REFERENCES `plan_revisions` (`plan_id`, `revision_no`);

ALTER TABLE `plan_change_history` ADD FOREIGN KEY (`event_id`) REFERENCES `review_events` (`id`);

ALTER TABLE `plan_change_history` ADD FOREIGN KEY (`approval_round_id`) REFERENCES `plan_change_approval_rounds` (`id`);

ALTER TABLE `cash_terms` ADD FOREIGN KEY (`product_id`) REFERENCES `products` (`id`);

ALTER TABLE `deposit_savings_terms` ADD FOREIGN KEY (`product_id`) REFERENCES `products` (`id`);

ALTER TABLE `fund_terms` ADD FOREIGN KEY (`product_id`) REFERENCES `products` (`id`);

ALTER TABLE `insurance_terms` ADD FOREIGN KEY (`product_id`) REFERENCES `products` (`id`);

ALTER TABLE `fund_total_return_indices` ADD FOREIGN KEY (`product_id`) REFERENCES `fund_terms` (`product_id`);

ALTER TABLE `insurance_refund_quotes` ADD FOREIGN KEY (`product_option_id`) REFERENCES `product_options` (`id`);

ALTER TABLE `insurance_refund_values` ADD FOREIGN KEY (`quote_id`) REFERENCES `insurance_refund_quotes` (`id`);

ALTER TABLE `recommendation_runs` ADD FOREIGN KEY (`policy_version_id`) REFERENCES `recommendation_policy_versions` (`id`);

ALTER TABLE `plan_simulations` ADD FOREIGN KEY (`run_id`) REFERENCES `recommendation_runs` (`id`);

ALTER TABLE `plan_simulations` ADD FOREIGN KEY (`policy_version_id`) REFERENCES `recommendation_policy_versions` (`id`);

ALTER TABLE `plan_simulations` ADD FOREIGN KEY (`risk_preference_id`) REFERENCES `risk_preferences` (`id`);

ALTER TABLE `plan_simulations` ADD FOREIGN KEY (`requested_by_user_id`) REFERENCES `users` (`id`);

ALTER TABLE `plan_revisions` ADD FOREIGN KEY (`policy_version_id`) REFERENCES `recommendation_policy_versions` (`id`);

ALTER TABLE `plan_revisions` ADD FOREIGN KEY (`confirmed_by_user_id`) REFERENCES `users` (`id`);

ALTER TABLE `plan_revision_items` ADD FOREIGN KEY (`origin_item_id`) REFERENCES `plan_revision_items` (`id`);

ALTER TABLE `plan_revision_items` ADD FOREIGN KEY (`replaces_item_id`) REFERENCES `plan_revision_items` (`id`);

ALTER TABLE `plan_holdings` ADD FOREIGN KEY (`plan_item_id`) REFERENCES `plan_revision_items` (`id`);

ALTER TABLE `banking_operations` ADD FOREIGN KEY (`holding_id`) REFERENCES `plan_holdings` (`id`);

ALTER TABLE `goal_maturity_receipts` ADD FOREIGN KEY (`goal_id`) REFERENCES `goals` (`id`);

ALTER TABLE `goal_maturity_receipts` ADD FOREIGN KEY (`holding_id`) REFERENCES `plan_holdings` (`id`);
