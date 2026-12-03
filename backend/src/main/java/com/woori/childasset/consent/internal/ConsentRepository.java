package com.woori.childasset.consent.internal;

import static com.woori.childasset.global.persistence.SqlTime.fromDb;
import static com.woori.childasset.global.persistence.SqlTime.toDb;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.woori.childasset.consent.api.Sector;
import com.woori.childasset.consent.domain.ConsentScope;
import com.woori.childasset.consent.domain.ConsentStatus;
import com.woori.childasset.consent.domain.ConsentType;
import com.woori.childasset.family.api.FamilyRole;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * SQL for DB-05 finance_connections (BE1 writes only) and DB-06 finance_consents.
 * {@code locking} appends FOR SHARE so reads are current even inside a caller's snapshot.
 */
@Repository
class ConsentRepository {
    private static final String CONSENT_COLUMNS =
            "id, family_id, user_id, consent_type, policy_version, scope_snapshot, granted_at, expires_at, revoked_at";
    private static final String CONNECTION_COLUMNS =
            "id, user_id, institution_code, sector, subject_key, resource_keys, status, connected_at, expires_at, disconnected_at";

    private final JdbcClient jdbc;
    private final JsonMapper json;

    ConsentRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    record ConsentRow(UUID id, UUID familyId, UUID userId, ConsentType type, String policyVersion, ConsentScope scope,
                      Instant grantedAt, Instant expiresAt, Instant revokedAt) {
        ConsentStatus status(Instant now) {
            return ConsentStatus.of(revokedAt, expiresAt, now);
        }
    }

    record ConnectionRow(UUID id, UUID userId, String institutionCode, Sector sector, String subjectKey,
                         Set<String> resourceKeys, String status, Instant connectedAt, Instant expiresAt,
                         Instant disconnectedAt) {
        /** CONNECTED and not yet expired at {@code now}. */
        boolean usable(Instant now) {
            return "CONNECTED".equals(status) && subjectKey != null && expiresAt != null && expiresAt.isAfter(now);
        }
    }

    // ---- families (BE1 owns the lock that serializes membership and consent changes)

    boolean lockFamily(UUID familyId) {
        return jdbc.sql("SELECT id FROM families WHERE id = ? FOR UPDATE")
                .param(familyId.toString())
                .query(String.class)
                .optional()
                .isPresent();
    }

    record MemberRow(UUID userId, FamilyRole role) {}

    List<MemberRow> activeMembers(UUID familyId, boolean locking) {
        return jdbc.sql("""
                        SELECT user_id, role FROM family_members
                        WHERE family_id = ? AND status = 'ACTIVE' ORDER BY user_id
                        """ + (locking ? " FOR SHARE" : ""))
                .param(familyId.toString())
                .query((rs, n) -> new MemberRow(UUID.fromString(rs.getString(1)), FamilyRole.valueOf(rs.getString(2))))
                .list();
    }

    Map<UUID, String> displayNames(List<UUID> userIds) {
        if (userIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, String> names = new java.util.HashMap<>();
        jdbc.sql("SELECT id, display_name FROM users WHERE id IN (:users)")
                .param("users", userIds.stream().map(UUID::toString).toList())
                .query((rs, n) -> names.put(UUID.fromString(rs.getString(1)), rs.getString(2)))
                .list();
        return names;
    }

    // ---- consents

    List<ConsentRow> consentsOf(UUID familyId, UUID userId) {
        return jdbc.sql("SELECT " + CONSENT_COLUMNS + """
                         FROM finance_consents WHERE family_id = ? AND user_id = ?
                        ORDER BY granted_at DESC, id DESC
                        """)
                .params(familyId.toString(), userId.toString())
                .query(this::consent)
                .list();
    }

    Optional<ConsentRow> findConsent(UUID consentId) {
        return jdbc.sql("SELECT " + CONSENT_COLUMNS + " FROM finance_consents WHERE id = ?")
                .param(consentId.toString())
                .query(this::consent)
                .optional();
    }

    /** Not revoked and not expired at {@code now}; at most one per (family, user, type) under the family lock. */
    Optional<ConsentRow> activeConsent(UUID familyId, UUID userId, ConsentType type, Instant now) {
        return jdbc.sql("SELECT " + CONSENT_COLUMNS + """
                         FROM finance_consents
                        WHERE family_id = ? AND user_id = ? AND consent_type = ?
                          AND revoked_at IS NULL AND (expires_at IS NULL OR expires_at > ?)
                        ORDER BY granted_at DESC LIMIT 1
                        """)
                .params(familyId.toString(), userId.toString(), type.name(), toDb(now))
                .query(this::consent)
                .optional();
    }

    List<ConsentRow> activeConsentsOfFamily(UUID familyId, Instant now, boolean locking) {
        return jdbc.sql("SELECT " + CONSENT_COLUMNS + """
                         FROM finance_consents
                        WHERE family_id = ? AND revoked_at IS NULL AND (expires_at IS NULL OR expires_at > ?)
                        ORDER BY user_id, consent_type, id
                        """ + (locking ? " FOR SHARE" : ""))
                .params(familyId.toString(), toDb(now))
                .query(this::consent)
                .list();
    }

    void insertConsent(UUID id, UUID familyId, UUID userId, ConsentType type, String policyVersion,
                       ConsentScope scope, Instant grantedAt, Instant expiresAt) {
        jdbc.sql("""
                        INSERT INTO finance_consents
                          (id, family_id, user_id, consent_type, policy_version, scope_snapshot, granted_at, expires_at, revoked_at)
                        VALUES (?, ?, ?, ?, ?, CAST(? AS JSON), ?, ?, NULL)
                        """)
                .params(id.toString(), familyId.toString(), userId.toString(), type.name(), policyVersion,
                        json.writeValueAsString(scope.toJson()), toDb(grantedAt), toDb(expiresAt))
                .update();
    }

    void revokeConsent(UUID consentId, Instant now) {
        jdbc.sql("UPDATE finance_consents SET revoked_at = ? WHERE id = ? AND revoked_at IS NULL")
                .params(toDb(now), consentId.toString())
                .update();
    }

    /** Revokes the leaver's active consents and other guardians' active shares addressed to the leaver. */
    int revokeOnLeave(UUID familyId, UUID leaverId, Instant now) {
        return jdbc.sql("""
                        UPDATE finance_consents SET revoked_at = ?
                        WHERE family_id = ? AND revoked_at IS NULL AND (expires_at IS NULL OR expires_at > ?)
                          AND (user_id = ?
                               OR (consent_type = 'FAMILY_SHARE'
                                   AND JSON_UNQUOTE(JSON_EXTRACT(scope_snapshot, '$.recipientGuardianId')) = ?))
                        """)
                .params(toDb(now), familyId.toString(), toDb(now), leaverId.toString(), leaverId.toString())
                .update();
    }

    // ---- connections

    List<ConnectionRow> connectionsOf(UUID userId) {
        return jdbc.sql("SELECT " + CONNECTION_COLUMNS + """
                         FROM finance_connections WHERE user_id = ?
                        ORDER BY institution_code, sector
                        """)
                .param(userId.toString())
                .query(this::connection)
                .list();
    }

    List<ConnectionRow> connectionsOfUsers(List<UUID> userIds, boolean locking) {
        if (userIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("SELECT " + CONNECTION_COLUMNS + """
                         FROM finance_connections WHERE user_id IN (:users)
                        ORDER BY user_id, institution_code, sector
                        """ + (locking ? " FOR SHARE" : ""))
                .param("users", userIds.stream().map(UUID::toString).toList())
                .query(this::connection)
                .list();
    }

    void connect(UUID connectionId, Instant now, Instant expiresAt) {
        jdbc.sql("""
                        UPDATE finance_connections
                        SET status = 'CONNECTED', connected_at = ?, expires_at = ?, disconnected_at = NULL
                        WHERE id = ?
                        """)
                .params(toDb(now), toDb(expiresAt), connectionId.toString())
                .update();
    }

    /** Never deletes rows: finance_collection_runs and raw copies keep their FK. */
    int disconnectAll(UUID userId, Instant now) {
        return jdbc.sql("""
                        UPDATE finance_connections SET status = 'DISCONNECTED', disconnected_at = ?
                        WHERE user_id = ? AND status = 'CONNECTED'
                        """)
                .params(toDb(now), userId.toString())
                .update();
    }

    void disconnect(UUID connectionId, Instant now) {
        jdbc.sql("""
                        UPDATE finance_connections SET status = 'DISCONNECTED', disconnected_at = ?
                        WHERE id = ? AND status = 'CONNECTED'
                        """)
                .params(toDb(now), connectionId.toString())
                .update();
    }

    private ConsentRow consent(ResultSet rs, int n) throws SQLException {
        ConsentType type = ConsentType.valueOf(rs.getString("consent_type"));
        Map<String, Object> scope = json.readValue(rs.getString("scope_snapshot"), new TypeReference<>() {});
        return new ConsentRow(UUID.fromString(rs.getString("id")), UUID.fromString(rs.getString("family_id")),
                UUID.fromString(rs.getString("user_id")), type, rs.getString("policy_version"),
                ConsentScope.parse(type, scope), time(rs, "granted_at"), time(rs, "expires_at"),
                time(rs, "revoked_at"));
    }

    private ConnectionRow connection(ResultSet rs, int n) throws SQLException {
        String keys = rs.getString("resource_keys");
        Set<String> resourceKeys = keys == null ? Set.of()
                : new TreeSet<>(json.readValue(keys, new TypeReference<List<String>>() {}));
        return new ConnectionRow(UUID.fromString(rs.getString("id")), UUID.fromString(rs.getString("user_id")),
                rs.getString("institution_code"), Sector.valueOf(rs.getString("sector")), rs.getString("subject_key"),
                resourceKeys, rs.getString("status"), time(rs, "connected_at"), time(rs, "expires_at"),
                time(rs, "disconnected_at"));
    }

    private static Instant time(ResultSet rs, String column) throws SQLException {
        return fromDb(rs.getObject(column, LocalDateTime.class));
    }
}
