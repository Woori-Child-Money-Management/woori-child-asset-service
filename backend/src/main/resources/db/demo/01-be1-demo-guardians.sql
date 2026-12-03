-- BE1 demo guardians and Mock MyData connections (local profile only).
-- Login is not implemented yet: no password hash is stored. Families and consents are not created here;
-- create them through F03~F09 with the X-Demo-Guardian-Id header.
-- subject_key / resource_keys match infra/database/mock/migration/V2__insert_mock_demo_data.sql.
-- Idempotent: existing users and connections are never overwritten.

SET @be1_a = 'b1000000-0000-4000-8000-00000000000a';
SET @be1_b = 'b1000000-0000-4000-8000-00000000000b';
SET @be1_c = 'b1000000-0000-4000-8000-00000000000c';
SET @be1_subject_a = '3c59f1ef-a656-586c-9d7e-7374aebdc9ef';
SET @be1_subject_b = '9905b8b9-e228-5e85-b25d-497aa0bba9f9';
SET @be1_now = UTC_TIMESTAMP(6);

INSERT INTO users (id, email, password_hash, display_name, status, created_at)
SELECT @be1_a, 'guardian-a@demo.woori.test', NULL, '보호자A', 'ACTIVE', @be1_now
WHERE NOT EXISTS (SELECT 1 FROM users WHERE id = @be1_a OR email = 'guardian-a@demo.woori.test');

INSERT INTO users (id, email, password_hash, display_name, status, created_at)
SELECT @be1_b, 'guardian-b@demo.woori.test', NULL, '보호자B', 'ACTIVE', @be1_now
WHERE NOT EXISTS (SELECT 1 FROM users WHERE id = @be1_b OR email = 'guardian-b@demo.woori.test');

INSERT INTO users (id, email, password_hash, display_name, status, created_at)
SELECT @be1_c, 'guardian-c@demo.woori.test', NULL, '보호자C', 'ACTIVE', @be1_now
WHERE NOT EXISTS (SELECT 1 FROM users WHERE id = @be1_c OR email = 'guardian-c@demo.woori.test');

INSERT INTO finance_connections (id, user_id, institution_code, sector, subject_key, resource_keys, status)
SELECT 'b1000000-0000-4000-8000-0000000000a1', @be1_a, 'MOCK_BANK', 'BANK', @be1_subject_a,
       JSON_ARRAY('DEMO-BANK-0'), 'AVAILABLE'
WHERE EXISTS (SELECT 1 FROM users WHERE id = @be1_a)
  AND NOT EXISTS (SELECT 1 FROM finance_connections
                  WHERE user_id = @be1_a AND institution_code = 'MOCK_BANK' AND sector = 'BANK');

INSERT INTO finance_connections (id, user_id, institution_code, sector, subject_key, resource_keys, status)
SELECT 'b1000000-0000-4000-8000-0000000000a2', @be1_a, 'MOCK_CARD', 'CARD', @be1_subject_a,
       JSON_ARRAY('DEMO-CARD'), 'AVAILABLE'
WHERE EXISTS (SELECT 1 FROM users WHERE id = @be1_a)
  AND NOT EXISTS (SELECT 1 FROM finance_connections
                  WHERE user_id = @be1_a AND institution_code = 'MOCK_CARD' AND sector = 'CARD');

INSERT INTO finance_connections (id, user_id, institution_code, sector, subject_key, resource_keys, status)
SELECT 'b1000000-0000-4000-8000-0000000000b1', @be1_b, 'MOCK_BANK', 'BANK', @be1_subject_b,
       JSON_ARRAY('DEMO-BANK-1'), 'AVAILABLE'
WHERE EXISTS (SELECT 1 FROM users WHERE id = @be1_b)
  AND NOT EXISTS (SELECT 1 FROM finance_connections
                  WHERE user_id = @be1_b AND institution_code = 'MOCK_BANK' AND sector = 'BANK');
