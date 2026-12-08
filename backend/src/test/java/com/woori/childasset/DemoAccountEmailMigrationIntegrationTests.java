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
        assertThat(jdbc.queryForList("SELECT * FROM family_members ORDER BY family_id, user_id"))
                .isEqualTo(originalMembers);
        assertThat(jdbc.queryForList("SELECT * FROM families ORDER BY id")).isEqualTo(originalFamilies);
        assertThat(jdbc.queryForList("SELECT * FROM finance_connections ORDER BY id"))
                .isEqualTo(originalConnections);
    }
}
