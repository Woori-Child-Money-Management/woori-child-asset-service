-- Optional local scenario. The invitation and consent are issued through the application.
SET NAMES utf8mb4;
CREATE TEMPORARY TABLE demo_family_email_check (
    conflicts INT NOT NULL,
    CONSTRAINT chk_demo_family_email_owner CHECK (conflicts = 0)
);
START TRANSACTION;
SET @family='d2be2612-0000-4000-8000-000000000001', @mom='d2be2612-0000-4000-8000-000000000011', @dad='d2be2612-0000-4000-8000-000000000012', @now=UTC_TIMESTAMP(6);

SET @mom_email = 'mom@example.test', @dad_email = 'dad@example.test';

SELECT id FROM users WHERE email IN (@mom_email, @dad_email) FOR UPDATE;
INSERT INTO demo_family_email_check (conflicts)
SELECT COUNT(*) FROM users
WHERE (email = @mom_email AND id <> @mom) OR (email = @dad_email AND id <> @dad);

INSERT INTO users (id,email,password_hash,display_name,status,created_at) VALUES
  (@mom, @mom_email, NULL, '이서윤', 'ACTIVE', @now),
  (@dad, @dad_email, NULL, '김도현', 'ACTIVE', @now)
ON DUPLICATE KEY UPDATE id=users.id;

INSERT INTO families (id,created_at) VALUES
  (@family, @now)
ON DUPLICATE KEY UPDATE id=families.id;

INSERT INTO family_members (family_id,user_id,role,status,joined_at,guardian_relationship) VALUES
  (@family, @mom, 'OWNER', 'ACTIVE', @now, 'MOTHER')
ON DUPLICATE KEY UPDATE user_id=family_members.user_id;

INSERT INTO finance_connections (id,user_id,institution_code,sector,subject_key,resource_keys,status) VALUES
  ('d2be2612-0000-4000-8000-000000000021', @mom, 'DEMO_WOORI_BANK', 'BANK', 'DEMO26S-MOM', JSON_ARRAY('DEMO26S-MA'), 'AVAILABLE'),
  ('d2be2612-0000-4000-8000-000000000022', @mom, 'DEMO_SHINHAN_BANK', 'BANK', 'DEMO26S-MOM', JSON_ARRAY('DEMO26S-MB'), 'AVAILABLE'),
  ('d2be2612-0000-4000-8000-000000000023', @mom, 'DEMO_KB_BANK', 'BANK', 'DEMO26S-MOM', JSON_ARRAY('DEMO26S-MC'), 'AVAILABLE'),
  ('d2be2612-0000-4000-8000-000000000024', @mom, 'DEMO_IBK_BANK', 'BANK', 'DEMO26S-MOM', JSON_ARRAY('DEMO26S-MD'), 'AVAILABLE'),
  ('d2be2612-0000-4000-8000-000000000025', @dad, 'DEMO_WOORI_BANK', 'BANK', 'DEMO26S-DAD', JSON_ARRAY('DEMO26S-DA'), 'AVAILABLE'),
  ('d2be2612-0000-4000-8000-000000000026', @dad, 'DEMO_SHINHAN_BANK', 'BANK', 'DEMO26S-DAD', JSON_ARRAY('DEMO26S-DB'), 'AVAILABLE'),
  ('d2be2612-0000-4000-8000-000000000027', @dad, 'DEMO_KB_BANK', 'BANK', 'DEMO26S-DAD', JSON_ARRAY('DEMO26S-DC'), 'AVAILABLE'),
  ('d2be2612-0000-4000-8000-000000000028', @mom, 'DEMO_WOORI_CARD', 'CARD', 'DEMO26S-MOM', JSON_ARRAY('DEMO26S-MX'), 'AVAILABLE'),
  ('d2be2612-0000-4000-8000-000000000029', @dad, 'DEMO_SHINHAN_CARD', 'CARD', 'DEMO26S-DAD', JSON_ARRAY('DEMO26S-DX'), 'AVAILABLE')
ON DUPLICATE KEY UPDATE id=finance_connections.id;

COMMIT;
DROP TEMPORARY TABLE demo_family_email_check;
