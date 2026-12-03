package com.woori.childasset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;


@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Tag("integration")
class Be1MigrationIntegrationTests {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void v3AppliesConnectionColumnsAndUniqueConstraints() {
        String user = UUID.randomUUID().toString();
        String email = "v3-" + user + "@example.test";
        jdbc.update("INSERT INTO users (id, email, display_name, status, created_at) VALUES (?, ?, 'V3', 'ACTIVE', NOW(6))",
                user, email);
        try {
            assertThatThrownBy(() -> jdbc.update(
                    "INSERT INTO users (id, email, display_name, status, created_at) VALUES (?, ?, 'V3', 'ACTIVE', NOW(6))",
                    UUID.randomUUID().toString(), email)).isInstanceOf(DataIntegrityViolationException.class);

            String insert = """
                    INSERT INTO finance_connections (id, user_id, institution_code, sector, subject_key, resource_keys, status)
                    VALUES (?, ?, 'MOCK_BANK', 'BANK', 'subject', JSON_ARRAY('DEMO-BANK-0'), 'AVAILABLE')
                    """;
            jdbc.update(insert, UUID.randomUUID().toString(), user);
            assertThat(jdbc.queryForObject(
                    "SELECT connected_at IS NULL FROM finance_connections WHERE user_id = ?", Boolean.class, user)).isTrue();
            assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID().toString(), user))
                    .isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            jdbc.update("DELETE FROM finance_connections WHERE user_id = ?", user);
            jdbc.update("DELETE FROM users WHERE id = ?", user);
        }
    }
}
