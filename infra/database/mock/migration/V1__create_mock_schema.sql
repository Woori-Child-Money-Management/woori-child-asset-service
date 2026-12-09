-- Initial schema for a database with no domain tables.

CREATE TABLE `mock_subjects` (
  `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
  `subject_key` VARCHAR(128) NOT NULL UNIQUE
) ENGINE=InnoDB;

CREATE TABLE `mock_institutions` (
  `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
  `institution_code` VARCHAR(40) NOT NULL UNIQUE,
  `sector` VARCHAR(16) NOT NULL
) ENGINE=InnoDB;

CREATE TABLE `mock_bank_accounts` (
  `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
  `subject_id` BIGINT NOT NULL,
  `institution_id` BIGINT NOT NULL,
  `account_key` VARCHAR(128) NOT NULL,
  `currency_code` CHAR(3) NOT NULL,
  UNIQUE KEY (`subject_id`, `institution_id`, `account_key`)
) ENGINE=InnoDB;

CREATE TABLE `mock_bank_transactions` (
  `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
  `account_id` BIGINT NOT NULL,
  `source_row_key` VARCHAR(128) NOT NULL,
  `transaction_number` VARCHAR(128),
  `transaction_date` DATE NOT NULL,
  `transaction_at` DATETIME(6),
  `direction` VARCHAR(8) NOT NULL,
  `original_type_code` VARCHAR(24) NOT NULL,
  `method` VARCHAR(24),
  `currency_code` CHAR(3) NOT NULL,
  `amount_krw` BIGINT,
  `balance_after_krw` BIGINT,
  `memo` VARCHAR(255),
  `counterparty_account_key` VARCHAR(128),
  `original_transaction_key` VARCHAR(128),
  `card_billing_hint` VARCHAR(128),
  UNIQUE KEY (`account_id`, `source_row_key`),
  KEY (`account_id`, `transaction_date`, `id`)
) ENGINE=InnoDB;

CREATE TABLE `mock_cards` (
  `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
  `subject_id` BIGINT NOT NULL,
  `institution_id` BIGINT NOT NULL,
  `card_key` VARCHAR(128) NOT NULL,
  UNIQUE KEY (`subject_id`, `institution_id`, `card_key`)
) ENGINE=InnoDB;

CREATE TABLE `mock_card_statements` (
  `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
  `card_id` BIGINT NOT NULL,
  `statement_key` VARCHAR(128) NOT NULL,
  `billing_month` DATE NOT NULL,
  `billed_total_krw` BIGINT,
  `payment_account_hint` VARCHAR(128),
  UNIQUE KEY (`card_id`, `statement_key`),
  KEY (`card_id`, `billing_month`, `id`)
) ENGINE=InnoDB;

CREATE TABLE `mock_card_statement_items` (
  `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
  `statement_id` BIGINT NOT NULL,
  `item_key` VARCHAR(128) NOT NULL,
  `approval_key` VARCHAR(128),
  `original_item_key` VARCHAR(128),
  `merchant_name` VARCHAR(160),
  `used_on` DATE,
  `currency_code` CHAR(3) NOT NULL,
  `purchase_amount_krw` BIGINT,
  `billed_amount_krw` BIGINT,
  `installment_no` INT,
  `installment_count` INT,
  `adjustment_type` VARCHAR(24),
  `adjustment_included_in_amount` BOOLEAN,
  UNIQUE KEY (`statement_id`, `item_key`)
) ENGINE=InnoDB;

CREATE TABLE `mock_month_coverage` (
  `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
  `subject_id` BIGINT NOT NULL,
  `institution_id` BIGINT NOT NULL,
  `resource_type` VARCHAR(32) NOT NULL,
  `resource_key` VARCHAR(128) NOT NULL,
  `month_start` DATE NOT NULL,
  `coverage_status` VARCHAR(20) NOT NULL,
  UNIQUE KEY (`subject_id`, `institution_id`, `resource_type`, `resource_key`, `month_start`)
) ENGINE=InnoDB;

ALTER TABLE `mock_bank_accounts` ADD FOREIGN KEY (`subject_id`) REFERENCES `mock_subjects` (`id`);

ALTER TABLE `mock_bank_accounts` ADD FOREIGN KEY (`institution_id`) REFERENCES `mock_institutions` (`id`);

ALTER TABLE `mock_bank_transactions` ADD FOREIGN KEY (`account_id`) REFERENCES `mock_bank_accounts` (`id`);

ALTER TABLE `mock_cards` ADD FOREIGN KEY (`subject_id`) REFERENCES `mock_subjects` (`id`);

ALTER TABLE `mock_cards` ADD FOREIGN KEY (`institution_id`) REFERENCES `mock_institutions` (`id`);

ALTER TABLE `mock_card_statements` ADD FOREIGN KEY (`card_id`) REFERENCES `mock_cards` (`id`);

ALTER TABLE `mock_card_statement_items` ADD FOREIGN KEY (`statement_id`) REFERENCES `mock_card_statements` (`id`);

ALTER TABLE `mock_month_coverage` ADD FOREIGN KEY (`subject_id`) REFERENCES `mock_subjects` (`id`);

ALTER TABLE `mock_month_coverage` ADD FOREIGN KEY (`institution_id`) REFERENCES `mock_institutions` (`id`);
