package com.woori.childasset.family.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.woori.childasset.family.api.FamilyPermission;
import com.woori.childasset.family.api.FamilyRole;
import com.woori.childasset.family.internal.FamilyRepository.InvitationRow;
import com.woori.childasset.family.internal.FamilyRepository.MemberRow;
import com.woori.childasset.family.internal.FamilyViews.AcceptResponse;
import com.woori.childasset.family.internal.FamilyViews.InviteResponse;
import com.woori.childasset.global.error.BusinessException;
import com.woori.childasset.global.error.ErrorCode;

/** F05 invite and F06 accept. Only the SHA-256 hex of the token is stored. */
@Service
class InvitationService {
    static final Duration VALIDITY = Duration.ofHours(72);
    static final int MAX_ACTIVE_GUARDIANS = 2;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final FamilyRepository families;
    private final Clock clock;

    InvitationService(FamilyRepository families, Clock clock) {
        this.families = families;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    InviteResponse invite(UUID actorId, UUID familyId, String inviteeEmail, boolean includeDemoInvitee) {
        if (inviteeEmail == null || inviteeEmail.isBlank() || inviteeEmail.length() > 254) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
        if (!families.lockFamily(familyId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        MemberRow me = families.findMember(familyId, actorId).filter(MemberRow::active)
                .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));
        if (!FamilyPermission.INVITE_GUARDIAN.allows(me.role())) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if (families.activeMembers(familyId).size() >= MAX_ACTIVE_GUARDIANS) {
            throw new BusinessException(ErrorCode.FAMILY_FULL);
        }
        var invitee = families.findUserByEmail(normalize(inviteeEmail))
                .filter(FamilyRepository.UserRow::active)
                .filter(u -> !u.id().equals(actorId))
                .filter(u -> families.findActiveMembershipOf(u.id()).isEmpty())
                .orElseThrow(() -> new BusinessException(ErrorCode.INVITEE_NOT_ELIGIBLE));

        families.cancelPendingInvitations(familyId);
        Instant now = clock.instant();
        Instant expiresAt = now.plus(VALIDITY);
        String token = newToken();
        UUID invitationId = UUID.randomUUID();
        families.insertInvitation(invitationId, familyId, actorId, invitee.id(), hash(token), expiresAt, now);
        return new InviteResponse(invitationId, "PENDING", expiresAt, token, includeDemoInvitee ? invitee.id() : null);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    AcceptResponse accept(UUID actorId, String token) {
        if (token == null || token.isBlank() || token.length() > 128) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
        String tokenHash = hash(token.trim());
        InvitationRow found = families.findInvitationByHash(tokenHash, false)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVITATION_INVALID));
        return acceptInvitation(actorId, found);
    }

    List<FamilyViews.PendingInvitation> received(UUID actorId) {
        return families.pendingInvitationsFor(actorId, clock.instant()).stream()
                .map(row -> new FamilyViews.PendingInvitation(row.id(), row.status(), row.expiresAt()))
                .toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    AcceptResponse acceptById(UUID actorId, UUID invitationId) {
        InvitationRow found = families.findInvitationById(invitationId, false)
                .filter(row -> actorId.equals(row.inviteeUserId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.INVITATION_INVALID));
        return acceptInvitation(actorId, found);
    }

    private AcceptResponse acceptInvitation(UUID actorId, InvitationRow found) {
        // Lock order: families -> users. All invitation writes take the family lock.
        families.lockFamily(found.familyId());
        families.lockUser(actorId).orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHENTICATED));
        InvitationRow invitation = families.findInvitationById(found.id(), true)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVITATION_INVALID));
        Instant now = clock.instant();
        var activeMembers = families.activeMembers(invitation.familyId());
        boolean hasOwner = activeMembers.stream().anyMatch(m -> m.role() == FamilyRole.OWNER);
        if (!"PENDING".equals(invitation.status()) || !invitation.expiresAt().isAfter(now)
                || !actorId.equals(invitation.inviteeUserId()) || !hasOwner) {
            throw new BusinessException(ErrorCode.INVITATION_INVALID);
        }
        if (families.findActiveMembershipOf(actorId).isPresent()) {
            throw new BusinessException(ErrorCode.ALREADY_IN_FAMILY);
        }
        if (activeMembers.size() >= MAX_ACTIVE_GUARDIANS) {
            throw new BusinessException(ErrorCode.FAMILY_FULL);
        }
        if (families.findMember(invitation.familyId(), actorId).isPresent()) {
            families.reactivateMember(invitation.familyId(), actorId, FamilyRole.INVITED_GUARDIAN, now);
        } else {
            families.insertMember(invitation.familyId(), actorId, FamilyRole.INVITED_GUARDIAN, now);
        }
        families.markInvitationAccepted(invitation.id(), now);
        return new AcceptResponse(invitation.id(), invitation.familyId(), "ACTIVE");
    }

    static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
