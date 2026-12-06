-- Read-only initial fixture verification. Run only against mock_mydata.
SELECT 'business_tables', COUNT(*)
FROM information_schema.TABLES
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_TYPE = 'BASE TABLE'
  AND TABLE_NAME <> 'flyway_schema_history';
SELECT 'foreign_keys', COUNT(*)
FROM information_schema.REFERENTIAL_CONSTRAINTS
WHERE CONSTRAINT_SCHEMA = DATABASE();
SELECT 'successful_initial_migrations', COUNT(*)
FROM flyway_schema_history WHERE version IN ('1','2') AND success = 1;
SELECT 'failed_migrations', COUNT(*) FROM flyway_schema_history WHERE success = 0;
SELECT 'mock_subjects', COUNT(*) FROM mock_subjects;
SELECT 'mock_institutions', COUNT(*) FROM mock_institutions;
SELECT 'mock_bank_accounts', COUNT(*) FROM mock_bank_accounts;
SELECT 'mock_bank_transactions', COUNT(*) FROM mock_bank_transactions;
SELECT 'mock_cards', COUNT(*) FROM mock_cards;
SELECT 'mock_card_statements', COUNT(*) FROM mock_card_statements;
SELECT 'mock_card_statement_items', COUNT(*) FROM mock_card_statement_items;
SELECT 'mock_month_coverage', COUNT(*) FROM mock_month_coverage;
SELECT 'available_months', COUNT(*) FROM mock_month_coverage WHERE coverage_status = 'AVAILABLE';
SELECT 'successful_migrations', COUNT(*)
FROM flyway_schema_history WHERE version IN ('1','2','3','4') AND success = 1;
SELECT 'asset_number_columns', COUNT(*)
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE()
  AND ((TABLE_NAME = 'mock_bank_accounts' AND COLUMN_NAME = 'account_num')
    OR (TABLE_NAME = 'mock_cards' AND COLUMN_NAME = 'card_num'));
SELECT 'statement_paid_out_columns', COUNT(*)
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_NAME = 'mock_card_statements' AND COLUMN_NAME = 'paid_out_date';
