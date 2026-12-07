ALTER TABLE mock_card_statements
    ADD COLUMN paid_out_date DATE NULL AFTER billing_month;
