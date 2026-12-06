# Mock MyData database migrations (development/demo)

The initial V1/V2 migrations are derived from `woori-won-mysql-setup.zip` (02 and 03), retaining every DDL and INSERT definition. Do not copy the service V2 migration again. Do not modify applied migrations; add a new version for changes. This directory is for mock fixtures only, not production financial data.

- `migration/V1__create_mock_schema.sql`: 8 business tables, 9 foreign keys.
- `migration/V2__insert_mock_demo_data.sql`: 85 seed rows.
- `migration/V3__add_card_statement_paid_out_date.sql`: actual card payment date for duplicate matching.
- `migration/V4__add_mock_asset_numbers.sql`: account/card numbers used by asset discovery. The HTTP client masks these before displaying them.
- `migrate.sh`: standalone Flyway OSS Docker runner; uses the `mysql` alias on the specified Docker network and only `mock_mydata`.
- `ci-test.sh`: creates a fresh disposable MySQL 8.4 database, runs migrations twice, checks exact initial counts, then cleans up. Update expected counts only alongside intentional later fixture changes. Never run this script against a shared DB.
- `verify-initial.sql`: read-only verification, initial fixture counts, V1–V4 history and discovery columns.

Apply all four migrations before running the current Mock MyData server. Service `bootRun` migrates only the service database; it does not migrate `mock_mydata`. A service health response of `UP` does not verify Mock DB compatibility. Missing V4 columns cause the account/card discovery endpoint to fail with `503 UPSTREAM_UNAVAILABLE`.

For a configured local `.env`, run `bash infra/local-dev.sh migrate-mock` from the project root, then run `bash infra/local-dev.sh mock` and `bash infra/local-dev.sh backend` in separate terminals. This migration command requires `MOCK_DB_URL`, `MOCK_MIGRATION_USER` and `MOCK_MIGRATION_PASSWORD`; the runtime reader uses `MOCK_DB_USER` and `MOCK_DB_PASSWORD` separately. Keep credentials in the untracked `.env`.

The optional institution selection fixtures and their loading order are in [be2-institution-selection/README.md](../demo/be2-institution-selection/README.md). They add a separate synthetic family and sources; existing families do not need to be reset.

CI uses the same Flyway image tag as deployment. The image and SQL have to pass the actual integration test before deployment. The image is pinned by version tag, not digest. The internal development JDBC connection allows public key retrieval and disables TLS; use verified TLS in production.

For deployment, create `mock_mydata_migrator` separately with privileges on `mock_mydata` only. Keep `mock_mydata_reader` read-only. Prepare a chmod 600 server-side env file containing `FLYWAY_PASSWORD=...`, without quotes. Never commit this file or credentials. Do not use root for the migration runner. Use the existing deployment lock and backup; run `bash infra/database/mock/migrate.sh cmm-dev_db-network /srv/cmm/secrets/mock-migration.env` only on the reviewed merged commit after CI passes. No database ports need to be published. The existing `cmm-deploy` still needs integration with this runner after DB initialization is verified. Do not run migrations in parallel or retry blindly after failures. MySQL DDL may be partially committed.
