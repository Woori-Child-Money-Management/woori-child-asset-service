-- BE1 family and finance consent constraints (docs/features/family-and-mydata/README.md §4).
-- Authentication tables are intentionally excluded until login is implemented.

ALTER TABLE `users`
  ADD CONSTRAINT `uk_users_email` UNIQUE (`email`);

ALTER TABLE `family_members`
  ADD INDEX `idx_family_members_user_status` (`user_id`, `status`);

ALTER TABLE `family_invitations`
  ADD CONSTRAINT `uk_family_invitations_token_hash` UNIQUE (`token_hash`);

-- subject_key: Mock MyData subject identifier (not a credential).
-- resource_keys: Mock account/card keys of this connection, e.g. ["DEMO-BANK-0"].
ALTER TABLE `finance_connections`
  ADD COLUMN `subject_key` VARCHAR(128) NULL AFTER `sector`,
  ADD COLUMN `resource_keys` JSON NULL AFTER `subject_key`,
  MODIFY COLUMN `connected_at` DATETIME(6) NULL,
  ADD CONSTRAINT `uk_finance_connections_user_institution_sector`
    UNIQUE (`user_id`, `institution_code`, `sector`);

ALTER TABLE `finance_consents`
  ADD INDEX `idx_finance_consents_family_user_type` (`family_id`, `user_id`, `consent_type`);
