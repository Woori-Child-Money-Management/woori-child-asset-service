package com.woori.childasset;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Creates isolated guardians for BE1 integration tests and removes every row they touched. */
final class Be1TestSupport {
    private final JdbcTemplate jdbc;
    private final List<UUID> users = new ArrayList<>();

    Be1TestSupport(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    UUID guardian(String name) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, email, display_name, status, created_at) VALUES (?, ?, ?, 'ACTIVE', NOW(6))",
                id.toString(), email(id), name);
        users.add(id);
        return id;
    }

    /** Seeds an AVAILABLE Mock connection the way the BE1 demo seed does. */
    UUID connection(UUID user, String institution, String sector, String subjectKey, String... resourceKeys) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO finance_connections (id, user_id, institution_code, sector, subject_key, resource_keys, status)
                VALUES (?, ?, ?, ?, ?, CAST(? AS JSON), 'AVAILABLE')
                """, id.toString(), user.toString(), institution, sector, subjectKey,
                "[" + String.join(",", java.util.Arrays.stream(resourceKeys).map(k -> "\"" + k + "\"").toList()) + "]");
        return id;
    }

    static String email(UUID id) {
        return "be1-" + id + "@example.test";
    }

    static RequestPostProcessor as(UUID guardian) {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(guardian.toString(), null, List.of()));
    }

    void cleanup() {
        for (UUID user : users) {
            String id = user.toString();
            List<String> families = jdbc.queryForList("SELECT family_id FROM family_members WHERE user_id = ?",
                    String.class, id);
            for (String family : families) {
                jdbc.update("DELETE FROM finance_consents WHERE family_id = ?", family);
                jdbc.update("DELETE FROM family_invitations WHERE family_id = ?", family);
                jdbc.update("DELETE FROM family_members WHERE family_id = ?", family);
                jdbc.update("DELETE FROM families WHERE id = ?", family);
            }
        }
        for (UUID user : users) {
            String id = user.toString();
            jdbc.update("DELETE FROM finance_consents WHERE user_id = ?", id);
            jdbc.update("DELETE FROM finance_connections WHERE user_id = ?", id);
            jdbc.update("DELETE FROM family_invitations WHERE inviter_user_id = ? OR invitee_user_id = ?", id, id);
            jdbc.update("DELETE FROM users WHERE id = ?", id);
        }
        users.clear();
    }
}
