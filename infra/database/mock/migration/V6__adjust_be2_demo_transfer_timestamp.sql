UPDATE mock_bank_transactions AS t
JOIN mock_bank_accounts AS a ON a.id = t.account_id
JOIN mock_subjects AS s ON s.id = a.subject_id
JOIN mock_institutions AS i ON i.id = a.institution_id
SET t.transaction_at = '2026-10-13 10:10:01'
WHERE s.subject_key = 'DEMO26S-MOM'
  AND i.institution_code = 'DEMO_KB_BANK'
  AND a.account_key = 'DEMO26S-MC'
  AND t.source_row_key = 'MC-2026-10-019'
  AND t.transaction_at = '2026-10-13 10:10:38';
