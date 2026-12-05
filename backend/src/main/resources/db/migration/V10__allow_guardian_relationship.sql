ALTER TABLE family_members
    DROP CHECK chk_family_guardian_relationship,
    MODIFY COLUMN guardian_relationship VARCHAR(8) NULL,
    ADD CONSTRAINT chk_family_guardian_relationship
        CHECK (guardian_relationship IN ('MOTHER', 'FATHER', 'GUARDIAN'));
