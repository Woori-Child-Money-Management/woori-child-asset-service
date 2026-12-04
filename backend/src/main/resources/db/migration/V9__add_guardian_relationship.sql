ALTER TABLE family_members
    ADD COLUMN guardian_relationship VARCHAR(6) NULL,
    ADD CONSTRAINT chk_family_guardian_relationship
        CHECK (guardian_relationship IN ('MOTHER', 'FATHER'));
