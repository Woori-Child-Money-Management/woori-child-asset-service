package com.woori.childasset.family.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.woori.childasset.family.api.FamilyAccessApi;
import com.woori.childasset.family.api.FamilyMembership;
import com.woori.childasset.family.api.FamilyPermission;
import com.woori.childasset.family.internal.FamilyRepository.MemberRow;
import com.woori.childasset.global.error.BusinessException;
import com.woori.childasset.global.error.ErrorCode;

@Service
class FamilyAccessService implements FamilyAccessApi {
    private final FamilyRepository families;

    FamilyAccessService(FamilyRepository families) {
        this.families = families;
    }

    @Override
    @Transactional(readOnly = true, noRollbackFor = BusinessException.class)
    public FamilyMembership requireActiveMember(UUID actorId, UUID familyId) {
        MemberRow member = storage(() -> families.findMember(familyId, actorId))
                .filter(MemberRow::active)
                .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));
        return new FamilyMembership(familyId, actorId, member.role());
    }

    @Override
    @Transactional(readOnly = true, noRollbackFor = BusinessException.class)
    public FamilyMembership requirePermission(UUID actorId, UUID familyId, FamilyPermission permission) {
        FamilyMembership membership = requireActiveMember(actorId, familyId);
        if (!permission.allows(membership.role())) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return membership;
    }

    @Override
    @Transactional(readOnly = true, noRollbackFor = BusinessException.class)
    public List<UUID> activeGuardianIds(UUID familyId) {
        return storage(() -> families.activeMembers(familyId)).stream().map(MemberRow::userId).toList();
    }

    @Override
    @Transactional(readOnly = true, noRollbackFor = BusinessException.class)
    public Optional<FamilyMembership> findActiveMembership(UUID actorId) {
        return storage(() -> families.findActiveMembershipOf(actorId))
                .map(m -> new FamilyMembership(m.familyId(), m.userId(), m.role()));
    }

    private static <T> T storage(Supplier<T> query) {
        try {
            return query.get();
        } catch (DataAccessException e) {
            throw new BusinessException(ErrorCode.UPSTREAM_UNAVAILABLE);
        }
    }
}
