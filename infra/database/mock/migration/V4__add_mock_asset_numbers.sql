ALTER TABLE mock_bank_accounts
    ADD COLUMN account_num VARCHAR(20) NULL AFTER account_key;

ALTER TABLE mock_cards
    ADD COLUMN card_num VARCHAR(19) NULL AFTER card_key;
