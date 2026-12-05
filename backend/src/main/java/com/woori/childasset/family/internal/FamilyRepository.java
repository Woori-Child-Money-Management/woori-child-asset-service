package com.woori.childasset.family.internal;

import static com.woori.childasset.global.persistence.SqlTime.fromDb;
import static com.woori.childasset.global.persistence.SqlTime.toDb;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.woori.childasset.family.api.FamilyRole;

/** SQL for DB-01~04. Row locks follow family.md §1: users for create, families → users otherwise. */
@Repository
class FamilyRepository {
    private final JdbcClient jdbc;

    FamilyRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    record UserRow(UUID id, String email, String displayName, String status) {
        boolean active() {
            return "ACTIVE".equals(status);
        }
    }

    record MemberRow(UUID familyId, UUID userId, String displayName, FamilyRole role, String status,
                     GuardianRelationship relationship) {
        boolean active() {
            return "ACTIVE".equals(status);
        }
    }

    record InvitationRow(UUID id, UUID familyId, UUID inviteeUserId, String status, Instant expiresAt) {}

    // ---- users

    Optional<UserRow> lockUser(UUID userId) {
        return jdbc.sql("SELECT id, email, display_name, status FROM users WHERE id = ? FOR UPDATE")
                .param(userId.toString())
                .query((rs, n) -> new UserRow(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getString(3),
                        rs.getString(4)))
                .optional();
    }

    Optional<UserRow> findUserByEmail(String normalizedEmail) {
        return jdbc.sql("SELECT id, email, display_name, status FROM users WHERE email = ?")
                .param(normalizedEmail)
                .query((rs, n) -> new UserRow(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getString(3),
                        rs.getString(4)))
                .optional();
    }

    // ---- families

    boolean lockFamily(UUID familyId) {
        return jdbc.sql("SELECT id FROM families WHERE id = ? FOR UPDATE")
                .param(familyId.toString())
                .query(String.class)
                .optional()
                .isPresent();
    }

    void insertFamily(UUID familyId, Instant now) {
        jdbc.sql("INSERT INTO families (id, created_at) VALUES (?, ?)")
                .params(familyId.toString(), toDb(now))
                .update();
    }

    // ---- members

    Optional<MemberRow> findMember(UUID familyId, UUID userId) {
        return jdbc.sql("""
                        SELECT m.family_id, m.user_id, u.display_name, m.role, m.status, m.guardian_relationship
                        FROM family_members m JOIN users u ON u.id = m.user_id
                        WHERE m.family_id = ? AND m.user_id = ?
                        """)
                .params(familyId.toString(), userId.toString())
                .query(FamilyRepository::member)
                .optional();
    }

    Optional<MemberRow> findActiveMembershipOf(UUID userId) {
        return jdbc.sql("""
                        SELECT m.family_id, m.user_id, u.display_name, m.role, m.status, m.guardian_relationship
                        FROM family_members m JOIN users u ON u.id = m.user_id
                        WHERE m.user_id = ? AND m.status = 'ACTIVE'
                        """)
                .param(userId.toString())
                .query(FamilyRepository::member)
                .optional();
    }

    List<MemberRow> activeMembers(UUID familyId) {
        return jdbc.sql("""
                        SELECT m.family_id, m.user_id, u.display_name, m.role, m.status, m.guardian_relationship
                        FROM family_members m JOIN users u ON u.id = m.user_id
                        WHERE m.family_id = ? AND m.status = 'ACTIVE'
                        ORDER BY m.joined_at, m.user_id
                        """)
                .param(familyId.toString())
                .query(FamilyRepository::member)
                .list();
    }

    void insertMember(UUID familyId, UUID userId, FamilyRole role, Instant now) {
        jdbc.sql("""
                        INSERT INTO family_members (family_id, user_id, role, status, joined_at, left_at)
                        VALUES (?, ?, ?, 'ACTIVE', ?, NULL)
                        """)
                .params(familyId.toString(), userId.toString(), role.name(), toDb(now))
                .update();
    }

    /** Re-join reuses the (family_id, user_id) row; previous membership period is not kept. */
    void reactivateMember(UUID familyId, UUID userId, FamilyRole role, Instant now) {
        jdbc.sql("""
                        UPDATE family_members SET role = ?, status = 'ACTIVE', joined_at = ?, left_at = NULL, guardian_relationship = NULL
                        WHERE family_id = ? AND user_id = ?
                        """)
                .params(role.name(), toDb(now), familyId.toString(), userId.toString())
                .update();
    }

    void markLeft(UUID familyId, UUID userId, Instant now) {
        jdbc.sql("UPDATE family_members SET status = 'LEFT', left_at = ? WHERE family_id = ? AND user_id = ?")
                .params(toDb(now), familyId.toString(), userId.toString())
                .update();
    }

    void updateRelationship(UUID familyId, UUID userId, GuardianRelationship relationship) {
        jdbc.sql("""
                        UPDATE family_members SET guardian_relationship = ?
                        WHERE family_id = ? AND user_id = ? AND status = 'ACTIVE'
                        """)
                .params(relationship.name(), familyId.toString(), userId.toString())
                .update();
    }

    void changeRole(UUID familyId, UUID userId, FamilyRole role) {
        jdbc.sql("UPDATE family_members SET role = ? WHERE family_id = ? AND user_id = ?")
                .params(role.name(), familyId.toString(), userId.toString())
                .update();
    }

    // ---- invitations

    void cancelPendingInvitations(UUID familyId) {
        jdbc.sql("UPDATE family_invitations SET status = 'CANCELED' WHERE family_id = ? AND status = 'PENDING'")
                .param(familyId.toString())
                .update();
    }

    void insertInvitation(UUID id, UUID familyId, UUID inviterId, UUID inviteeId, String tokenHash,
                          Instant expiresAt, Instant now) {
        jdbc.sql("""
                        INSERT INTO family_invitations
                          (id, family_id, inviter_user_id, invitee_user_id, token_hash, status, expires_at, accepted_at, created_at)
                        VALUES (?, ?, ?, ?, ?, 'PENDING', ?, NULL, ?)
                        """)
                .params(id.toString(), familyId.toString(), inviterId.toString(), inviteeId.toString(), tokenHash,
                        toDb(expiresAt), toDb(now))
                .update();
    }

    Optional<InvitationRow> findInvitationByHash(String tokenHash, boolean forUpdate) {
        return jdbc.sql("""
                        SELECT id, family_id, invitee_user_id, status, expires_at
                        FROM family_invitations WHERE token_hash = ?
                        """ + (forUpdate ? " FOR UPDATE" : ""))
                .param(tokenHash)
                .query(FamilyRepository::invitation)
                .optional();
    }

    Optional<InvitationRow> findInvitationById(UUID invitationId, boolean forUpdate) {
        return jdbc.sql("""
                        SELECT id, family_id, invitee_user_id, status, expires_at
                        FROM family_invitations WHERE id = ?
                        """ + (forUpdate ? " FOR UPDATE" : ""))
                .param(invitationId.toString()).query(FamilyRepository::invitation).optional();
    }

    List<InvitationRow> pendingInvitationsFor(UUID inviteeId, Instant now) {
        return jdbc.sql("""
                        SELECT id, family_id, invitee_user_id, status, expires_at
                        FROM family_invitations
                        WHERE invitee_user_id = ? AND status = 'PENDING' AND expires_at > ?
                        ORDER BY created_at DESC, id DESC
                        """)
                .params(inviteeId.toString(), toDb(now)).query(FamilyRepository::invitation).list();
    }

    Optional<InvitationRow> latestPendingInvitation(UUID familyId) {
        return jdbc.sql("""
                        SELECT id, family_id, invitee_user_id, status, expires_at
                        FROM family_invitations WHERE family_id = ? AND status = 'PENDING'
                        ORDER BY created_at DESC LIMIT 1
                        """)
                .param(familyId.toString())
                .query(FamilyRepository::invitation)
                .optional();
    }

    void markInvitationAccepted(UUID invitationId, Instant now) {
        jdbc.sql("UPDATE family_invitations SET status = 'ACCEPTED', accepted_at = ? WHERE id = ?")
                .params(toDb(now), invitationId.toString())
                .update();
    }

    private static MemberRow member(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        String relationship = rs.getString(6);
        return new MemberRow(UUID.fromString(rs.getString(1)), UUID.fromString(rs.getString(2)), rs.getString(3),
                FamilyRole.valueOf(rs.getString(4)), rs.getString(5),
                relationship == null ? null : GuardianRelationship.valueOf(relationship));
    }

    private static InvitationRow invitation(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        String invitee = rs.getString(3);
        return new InvitationRow(UUID.fromString(rs.getString(1)), UUID.fromString(rs.getString(2)),
                invitee == null ? null : UUID.fromString(invitee), rs.getString(4),
                fromDb(rs.getObject(5, LocalDateTime.class)));
    }
}
