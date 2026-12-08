-- Lock the two seeded users while validating and changing their login addresses.
SET @demo_mom_id = 'd2be2612-0000-4000-8000-000000000011',
    @demo_dad_id = 'd2be2612-0000-4000-8000-000000000012';

CREATE TEMPORARY TABLE demo_email_migration_check (
    matching_users INT NOT NULL,
    CONSTRAINT chk_standard_demo_email_state CHECK (matching_users = 2)
);

START TRANSACTION;

SELECT id FROM users WHERE id IN (@demo_mom_id, @demo_dad_id) FOR UPDATE;

-- Accept both the seeded state and the fully renamed state. Reject a missing user,
-- a different address, or a partially applied rename.
INSERT INTO demo_email_migration_check (matching_users)
SELECT GREATEST(
    COUNT(CASE WHEN (id = @demo_mom_id AND BINARY email = 'standard-be2-mom@example.test')
                      OR (id = @demo_dad_id AND BINARY email = 'standard-be2-dad@example.test') THEN 1 END),
    COUNT(CASE WHEN (id = @demo_mom_id AND BINARY email = 'mom@example.test')
                      OR (id = @demo_dad_id AND BINARY email = 'dad@example.test') THEN 1 END)
)
FROM users
WHERE id IN (@demo_mom_id, @demo_dad_id);

-- The unique email constraint makes a collision fail the whole UPDATE.
UPDATE users
SET email = CASE WHEN id = @demo_mom_id THEN 'mom@example.test' ELSE 'dad@example.test' END
WHERE (id = @demo_mom_id AND BINARY email = 'standard-be2-mom@example.test')
   OR (id = @demo_dad_id AND BINARY email = 'standard-be2-dad@example.test');

COMMIT;
DROP TEMPORARY TABLE demo_email_migration_check;
