-- Four independent local demo families using the existing mock transaction fixtures.
SET NAMES utf8mb4;
START TRANSACTION;

INSERT INTO users (id, email, password_hash, display_name, status, created_at) VALUES
  ('d2be2612-0000-4000-8000-000000000211', 'mom2@example.test', NULL, '이서윤', 'ACTIVE', UTC_TIMESTAMP(6)),
  ('d2be2612-0000-4000-8000-000000000212', 'dad2@example.test', NULL, '김도현', 'ACTIVE', UTC_TIMESTAMP(6)),
  ('d2be2612-0000-4000-8000-000000000311', 'mom3@example.test', NULL, '이서윤', 'ACTIVE', UTC_TIMESTAMP(6)),
  ('d2be2612-0000-4000-8000-000000000312', 'dad3@example.test', NULL, '김도현', 'ACTIVE', UTC_TIMESTAMP(6)),
  ('d2be2612-0000-4000-8000-000000000411', 'mom4@example.test', NULL, '이서윤', 'ACTIVE', UTC_TIMESTAMP(6)),
  ('d2be2612-0000-4000-8000-000000000412', 'dad4@example.test', NULL, '김도현', 'ACTIVE', UTC_TIMESTAMP(6)),
  ('d2be2612-0000-4000-8000-000000000511', 'mom5@example.test', NULL, '이서윤', 'ACTIVE', UTC_TIMESTAMP(6)),
  ('d2be2612-0000-4000-8000-000000000512', 'dad5@example.test', NULL, '김도현', 'ACTIVE', UTC_TIMESTAMP(6));

INSERT INTO families (id, created_at) VALUES
  ('d2be2612-0000-4000-8000-000000000201', UTC_TIMESTAMP(6)),
  ('d2be2612-0000-4000-8000-000000000301', UTC_TIMESTAMP(6)),
  ('d2be2612-0000-4000-8000-000000000401', UTC_TIMESTAMP(6)),
  ('d2be2612-0000-4000-8000-000000000501', UTC_TIMESTAMP(6));

-- Only mom is a family member before the invitation is accepted.
INSERT INTO family_members (family_id, user_id, role, status, joined_at, guardian_relationship) VALUES
  ('d2be2612-0000-4000-8000-000000000201', 'd2be2612-0000-4000-8000-000000000211', 'OWNER', 'ACTIVE', UTC_TIMESTAMP(6), 'MOTHER'),
  ('d2be2612-0000-4000-8000-000000000301', 'd2be2612-0000-4000-8000-000000000311', 'OWNER', 'ACTIVE', UTC_TIMESTAMP(6), 'MOTHER'),
  ('d2be2612-0000-4000-8000-000000000401', 'd2be2612-0000-4000-8000-000000000411', 'OWNER', 'ACTIVE', UTC_TIMESTAMP(6), 'MOTHER'),
  ('d2be2612-0000-4000-8000-000000000501', 'd2be2612-0000-4000-8000-000000000511', 'OWNER', 'ACTIVE', UTC_TIMESTAMP(6), 'MOTHER');

INSERT INTO finance_connections (id, user_id, institution_code, sector, subject_key, resource_keys, status)
SELECT CONCAT('d2be2612-0000-4000-8000-000000000', demo_group.number, asset.connection_suffix),
       CONCAT('d2be2612-0000-4000-8000-000000000', demo_group.number, asset.user_suffix),
       asset.institution_code, asset.sector, asset.subject_key, JSON_ARRAY(asset.resource_key), 'AVAILABLE'
FROM (SELECT 2 AS number UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5) AS demo_group
CROSS JOIN (
  SELECT '21' AS connection_suffix, '11' AS user_suffix, 'DEMO_WOORI_BANK' AS institution_code, 'BANK' AS sector, 'DEMO26S-MOM' AS subject_key, 'DEMO26S-MA' AS resource_key
  UNION ALL
  SELECT '22', '11', 'DEMO_SHINHAN_BANK', 'BANK', 'DEMO26S-MOM', 'DEMO26S-MB'
  UNION ALL
  SELECT '23', '11', 'DEMO_KB_BANK', 'BANK', 'DEMO26S-MOM', 'DEMO26S-MC'
  UNION ALL
  SELECT '24', '11', 'DEMO_IBK_BANK', 'BANK', 'DEMO26S-MOM', 'DEMO26S-MD'
  UNION ALL
  SELECT '25', '12', 'DEMO_WOORI_BANK', 'BANK', 'DEMO26S-DAD', 'DEMO26S-DA'
  UNION ALL
  SELECT '26', '12', 'DEMO_SHINHAN_BANK', 'BANK', 'DEMO26S-DAD', 'DEMO26S-DB'
  UNION ALL
  SELECT '27', '12', 'DEMO_KB_BANK', 'BANK', 'DEMO26S-DAD', 'DEMO26S-DC'
  UNION ALL
  SELECT '28', '11', 'DEMO_WOORI_CARD', 'CARD', 'DEMO26S-MOM', 'DEMO26S-MX'
  UNION ALL
  SELECT '29', '12', 'DEMO_SHINHAN_CARD', 'CARD', 'DEMO26S-DAD', 'DEMO26S-DX'
) AS asset;

COMMIT;
