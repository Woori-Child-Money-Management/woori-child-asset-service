package com.woori.mockmydata;

import org.flywaydb.core.Flyway;

/** Applies the independent mock source database migrations with a dedicated migration account. */
public final class MockMyDataMigration {
    private MockMyDataMigration() {}

    public static void main(String[] args) {
        Flyway.configure()
                .dataSource(required("MOCK_DB_URL"), required("MOCK_MIGRATION_USER"),
                        required("MOCK_MIGRATION_PASSWORD"))
                .locations("filesystem:" + System.getenv().getOrDefault("MOCK_MIGRATIONS_DIR",
                        "../infra/database/mock/migration"))
                .defaultSchema("mock_mydata")
                .schemas("mock_mydata")
                .createSchemas(false)
                .cleanDisabled(true)
                .baselineOnMigrate(false)
                .validateMigrationNaming(true)
                .load().migrate();
    }

    private static String required(String key) {
        String value = System.getenv(key);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing environment variable: " + key);
        }
        return value;
    }
}
