-- Change only the display names of the eight local demo accounts seeded in V13.
SET NAMES utf8mb4;

UPDATE users
JOIN (
  SELECT 'd2be2612-0000-4000-8000-000000000211' AS id, 'mom2@example.test' AS email, '박서연' AS display_name
  UNION ALL SELECT 'd2be2612-0000-4000-8000-000000000212', 'dad2@example.test', '최민준'
  UNION ALL SELECT 'd2be2612-0000-4000-8000-000000000311', 'mom3@example.test', '정하은'
  UNION ALL SELECT 'd2be2612-0000-4000-8000-000000000312', 'dad3@example.test', '한지호'
  UNION ALL SELECT 'd2be2612-0000-4000-8000-000000000411', 'mom4@example.test', '윤수빈'
  UNION ALL SELECT 'd2be2612-0000-4000-8000-000000000412', 'dad4@example.test', '강태윤'
  UNION ALL SELECT 'd2be2612-0000-4000-8000-000000000511', 'mom5@example.test', '임나연'
  UNION ALL SELECT 'd2be2612-0000-4000-8000-000000000512', 'dad5@example.test', '오현우'
) AS demo_guardian ON users.id = demo_guardian.id AND users.email = demo_guardian.email
SET users.display_name = demo_guardian.display_name;
