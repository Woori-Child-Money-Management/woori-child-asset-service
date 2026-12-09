package com.woori.childasset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

@Tag("integration")
@Testcontainers
class DemoAccountEmailMigrationIntegrationTests {
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer(DockerImageName.parse("mysql:8.4"));

    @Test
    void v11UpgradePreservesExistingAccountsAndRejectsAnEmailCollisionAtomically() {
        var dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        var jdbc = new JdbcTemplate(dataSource);
        Flyway.configure().dataSource(dataSource)
                .locations("classpath:db/migration", "classpath:db/migration-local")
                .target("11").load().migrate();

        String momId = "d2be2612-0000-4000-8000-000000000011";
        String dadId = "d2be2612-0000-4000-8000-000000000012";
        for (String userId : new String[]{momId, dadId}) {
            jdbc.update("UPDATE users SET password_hash = ? WHERE id = ?",
                    new BCryptPasswordEncoder().encode(UUID.randomUUID().toString()), userId);
        }
        var originalUsers = jdbc.queryForList("""
                SELECT id, password_hash, display_name, status, created_at FROM users
                WHERE id IN (?, ?) ORDER BY id
                """, momId, dadId);
        var originalMembers = jdbc.queryForList("SELECT * FROM family_members ORDER BY family_id, user_id");
        var originalFamilies = jdbc.queryForList("SELECT * FROM families ORDER BY id");
        var originalConnections = jdbc.queryForList("SELECT * FROM finance_connections ORDER BY id");
        assertThat(originalConnections).hasSize(9);

        String conflictingUser = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO users (id, email, display_name, status, created_at)
                VALUES (?, 'dad@example.test', 'Test user', 'ACTIVE', NOW(6))
                """, conflictingUser);

        var flyway = Flyway.configure().dataSource(dataSource)
                .locations("classpath:db/migration", "classpath:db/migration-local").load();
        assertThatThrownBy(flyway::migrate).isInstanceOf(FlywayException.class);
        assertThat(jdbc.queryForList("SELECT email FROM users WHERE id IN (?, ?) ORDER BY id",
                String.class, momId, dadId)).containsExactly(
                "standard-be2-mom@example.test", "standard-be2-dad@example.test");

        jdbc.update("DELETE FROM users WHERE id = ?", conflictingUser);
        flyway.repair();
        flyway.migrate();

        assertThat(jdbc.queryForList("SELECT email FROM users WHERE id IN (?, ?) ORDER BY id",
                String.class, momId, dadId)).containsExactly("mom@example.test", "dad@example.test");
        assertThat(jdbc.queryForList("""
                SELECT id, password_hash, display_name, status, created_at FROM users
                WHERE id IN (?, ?) ORDER BY id
                """, momId, dadId)).isEqualTo(originalUsers);
        // V12 이메일 변경은 기존 행을 바꾸지 않는다. V13은 시연 가구 2~5(4가구)만 추가한다.
        var members = jdbc.queryForList("SELECT * FROM family_members ORDER BY family_id, user_id");
        assertThat(members).containsAll(originalMembers);
        assertThat(added(members, originalMembers, "family_id")).containsExactlyElementsOf(ADDITIONAL_FAMILIES);

        var families = jdbc.queryForList("SELECT * FROM families ORDER BY id");
        assertThat(families).containsAll(originalFamilies);
        assertThat(added(families, originalFamilies, "id")).containsExactlyElementsOf(ADDITIONAL_FAMILIES);

        var connections = jdbc.queryForList("SELECT * FROM finance_connections ORDER BY id");
        assertThat(connections).containsAll(originalConnections).hasSize(originalConnections.size() * 5);
        assertThat(added(connections, originalConnections, "user_id"))
                .allMatch(user -> user.matches("d2be2612-0000-4000-8000-000000000[2-5]1[12]"));
    }

    /** V13__seed_additional_demo_families.sql이 추가하는 시연 가구. */
    private static final java.util.List<String> ADDITIONAL_FAMILIES = java.util.List.of(
            "d2be2612-0000-4000-8000-000000000201",
            "d2be2612-0000-4000-8000-000000000301",
            "d2be2612-0000-4000-8000-000000000401",
            "d2be2612-0000-4000-8000-000000000501");

    private static java.util.List<String> added(java.util.List<java.util.Map<String, Object>> after,
                                                java.util.List<java.util.Map<String, Object>> before, String column) {
        return after.stream().filter(row -> !before.contains(row))
                .map(row -> String.valueOf(row.get(column))).distinct().sorted().toList();
    }
}
