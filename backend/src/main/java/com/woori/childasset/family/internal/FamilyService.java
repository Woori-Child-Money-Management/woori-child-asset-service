package com.woori.childasset.family.internal;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.woori.childasset.family.api.FamilyAccessApi;
import com.woori.childasset.family.api.FamilyMemberLeaveHandler;
import com.woori.childasset.family.api.FamilyMembership;
import com.woori.childasset.family.api.FamilyPermission;
import com.woori.childasset.family.api.FamilyRole;
import com.woori.childasset.family.internal.FamilyRepository.MemberRow;
import com.woori.childasset.family.internal.FamilyViews.FamilyDetail;
import com.woori.childasset.family.internal.FamilyViews.Member;
import com.woori.childasset.family.internal.FamilyViews.PendingInvitation;
import com.woori.childasset.global.error.BusinessException;
import com.woori.childasset.global.error.ErrorCode;

/** F03 create, F04 detail, F07 leave. */
@Service
class FamilyService {
    private final FamilyRepository families;
    private final FamilyAccessApi access;
    private final ObjectProvider<FamilyMemberLeaveHandler> leaveHandlers;
    private final Clock clock;

    FamilyService(FamilyRepository families, FamilyAccessApi access, ObjectProvider<FamilyMemberLeaveHandler> leaveHandlers,
                  Clock clock) {
        this.families = families;
        this.access = access;
        this.leaveHandlers = leaveHandlers;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    FamilyDetail create(UUID actorId) {
        var user = families.lockUser(actorId).orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHENTICATED));
        if (!user.active()) {
            throw new BusinessException(ErrorCode.UNAUTHENTICATED);
        }
        if (families.findActiveMembershipOf(actorId).isPresent()) {
            throw new BusinessException(ErrorCode.ALREADY_IN_FAMILY);
        }
        Instant now = clock.instant();
        UUID familyId = UUID.randomUUID();
        families.insertFamily(familyId, now);
        families.insertMember(familyId, actorId, FamilyRole.OWNER, now);
        return detail(familyId, FamilyRole.OWNER, now);
    }

    @Transactional(readOnly = true)
    FamilyDetail get(UUID actorId, UUID familyId) {
        FamilyMembership membership = access.requirePermission(actorId, familyId, FamilyPermission.VIEW_FAMILY);
        return detail(familyId, membership.role(), clock.instant());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    FamilyDetail updateRelationship(UUID actorId, UUID familyId, GuardianRelationship relationship) {
        if (!families.lockFamily(familyId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        FamilyMembership membership = access.requireActiveMember(actorId, familyId);
        families.updateRelationship(familyId, actorId, relationship);
        return detail(familyId, membership.role(), clock.instant());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    void leave(UUID actorId, UUID familyId) {
        if (!families.lockFamily(familyId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        families.lockUser(actorId).orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHENTICATED));
        MemberRow me = families.findMember(familyId, actorId)
                .filter(MemberRow::active)
                .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));
        Instant now = clock.instant();
        if (me.role() == FamilyRole.OWNER) {
            families.activeMembers(familyId).stream()
                    .filter(other -> !other.userId().equals(actorId))
                    .findFirst()
                    .ifPresent(successor -> families.changeRole(familyId, successor.userId(), FamilyRole.OWNER));
        }
        families.markLeft(familyId, actorId, now);
        families.cancelPendingInvitations(familyId);
        leaveHandlers.orderedStream().forEach(handler -> handler.onMemberLeft(familyId, actorId, now));
    }

    private FamilyDetail detail(UUID familyId, FamilyRole myRole, Instant now) {
        List<Member> members = families.activeMembers(familyId).stream()
                .map(m -> new Member(m.userId(), m.displayName(), m.role(), m.status(), m.relationship()))
                .toList();
        PendingInvitation pending = myRole != FamilyRole.OWNER ? null
                : families.latestPendingInvitation(familyId)
                        .map(i -> new PendingInvitation(i.id(), i.expiresAt().isAfter(now) ? "PENDING" : "EXPIRED",
                                i.expiresAt()))
                        .orElse(null);
        return new FamilyDetail(familyId, myRole, members, pending);
    }
}
