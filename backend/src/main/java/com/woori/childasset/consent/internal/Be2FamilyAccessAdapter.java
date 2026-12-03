package com.woori.childasset.consent.internal;

import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.woori.childasset.consent.internal.ConsentRepository.MemberRow;
import com.woori.childasset.family.api.FamilyAccessApi;
import com.woori.childasset.family.api.FamilyPermission;
import com.woori.childasset.family.api.FamilyRole;
import com.woori.childasset.global.error.BusinessException;
import com.woori.childasset.global.error.ErrorCode;
import com.woori.childasset.householdfinance.dashboard.DashboardQueryService;
import com.woori.childasset.householdfinance.goal.ChildService;
import com.woori.childasset.householdfinance.goal.InitialPlanService;
import com.woori.childasset.householdfinance.goal.InitialPlanService.Action;
import com.woori.childasset.householdfinance.goal.InitialPlanService.FamilyAccess;

/** BE1 implementation of BE2's family-permission ports (child list, dashboard, initial plan). */
@Component
class Be2FamilyAccessAdapter implements ChildService.ChildReadAccess, DashboardQueryService.Access,
        InitialPlanService.Access {
    private final FamilyAccessApi family;
    private final ConsentRepository repository;

    Be2FamilyAccessAdapter(FamilyAccessApi family, ConsentRepository repository) {
        this.family = family;
        this.repository = repository;
    }

    /** ChildReadAccess: false for non-members, failure for storage errors. */
    @Override
    public boolean allowed(UUID actorId, UUID familyId) {
        return permitted(actorId, familyId, FamilyPermission.VIEW_FAMILY);
    }

    /** DashboardQueryService.Access. */
    @Override
    public boolean canRead(UUID actorId, UUID familyId) {
        return permitted(actorId, familyId, FamilyPermission.VIEW_FAMILY);
    }

    /**
     * InitialPlanService.Access: null when the action is not permitted; otherwise the current roster.
     * G05 CONFIRM inside a transaction locks the family row so the roster cannot change before commit.
     */
    @Override
    public FamilyAccess find(UUID actor, UUID familyId, Action action) {
        FamilyPermission permission = switch (action) {
            case READ -> FamilyPermission.VIEW_FAMILY;
            case EDIT, DELETE -> FamilyPermission.MANAGE_CHILD_GOAL;
            case CONFIRM -> FamilyPermission.CONFIGURE_INITIAL_PLAN;
        };
        try {
            boolean locking = action == Action.CONFIRM && TransactionSynchronizationManager.isActualTransactionActive();
            if (locking && !repository.lockFamily(familyId)) {
                return null;
            }
            List<MemberRow> members = repository.activeMembers(familyId, locking);
            var me = members.stream().filter(m -> m.userId().equals(actor)).findFirst();
            if (me.isEmpty() || !permission.allows(me.get().role())) {
                return null;
            }
            UUID leader = members.stream().filter(m -> m.role() == FamilyRole.OWNER).map(MemberRow::userId)
                    .findFirst().orElse(null);
            if (leader == null) {
                return null;
            }
            var guardians = new HashSet<UUID>();
            members.forEach(m -> guardians.add(m.userId()));
            return new FamilyAccess(leader, guardians);
        } catch (DataAccessException e) {
            throw Be2Grants.translate(new BusinessException(ErrorCode.UPSTREAM_UNAVAILABLE));
        }
    }

    private boolean permitted(UUID actorId, UUID familyId, FamilyPermission permission) {
        try {
            family.requirePermission(actorId, familyId, permission);
            return true;
        } catch (BusinessException e) {
            if (e.code() == ErrorCode.FORBIDDEN) {
                return false;
            }
            throw Be2Grants.translate(e);
        }
    }
}
