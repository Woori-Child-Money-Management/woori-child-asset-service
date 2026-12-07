package com.woori.childasset.consent.internal;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.woori.childasset.consent.api.FinanceAccess;
import com.woori.childasset.consent.api.FinanceAccessApi;
import com.woori.childasset.consent.api.GuardianAccess;
import com.woori.childasset.consent.api.ShareLevel;
import com.woori.childasset.family.api.FamilyPermission;
import com.woori.childasset.family.api.FamilyRole;
import com.woori.childasset.global.error.BusinessException;
import com.woori.childasset.global.error.ErrorCode;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AccessSnapshot;
import com.woori.childasset.householdfinance.collection.CollectionAccess;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Grant;

/**
 * BE1 implementation of BE2's analysis and collection ports. Permissions follow family.md §2;
 * consent, source and share rules come from {@link FinanceAccessApi}.
 */
@Component
class Be2FinanceAnalysisAccessAdapter implements FinanceAnalysisService.Access, CollectionAccess {
    private final FinanceAccessApi finance;
    private final ConsentRepository repository;

    Be2FinanceAnalysisAccessAdapter(FinanceAccessApi finance, ConsentRepository repository) {
        this.finance = finance;
        this.repository = repository;
    }

    @Override
    public List<Grant> authorizedGrants(UUID actorId, UUID familyId, java.time.LocalDate from, java.time.LocalDate to) {
        // Consents are evaluated at request time and cover any requested completed-month interval.
        return Be2Grants.allGrants(requireAnalysisStart(actorId, familyId));
    }

    @Override
    public AccessSnapshot requireStart(UUID actorId, UUID familyId) {
        return snapshot(requireAnalysisStart(actorId, familyId));
    }

    record AnalysisReadiness(boolean owner, int guardianCount, int readyGuardianCount) {
        boolean allGuardiansReady() {
            return guardianCount > 0 && guardianCount == readyGuardianCount;
        }
    }

    AnalysisReadiness analysisReadiness(UUID actorId, UUID familyId) {
        return readiness(finance.getFinanceAccess(actorId, familyId));
    }

    private FinanceAccess requireAnalysisStart(UUID actorId, UUID familyId) {
        var access = read(actorId, familyId, FamilyPermission.START_ANALYSIS, false);
        var readiness = readiness(access);
        if (!readiness.owner()) {
            throw new FinanceAnalysisService.AnalysisFailure(FinanceAnalysisService.FailureCode.FORBIDDEN);
        }
        if (readiness.guardianCount() > 1 && !readiness.allGuardiansReady()) {
            throw new FinanceAnalysisService.AnalysisFailure(FinanceAnalysisService.FailureCode.CONSENTS_PENDING);
        }
        return access;
    }

    private static AnalysisReadiness readiness(FinanceAccess access) {
        int ready = (int) access.guardians().stream().filter(GuardianAccess::collectable).count();
        return new AnalysisReadiness(access.actorRole() == FamilyRole.OWNER, access.guardians().size(), ready);
    }

    @Override
    public AccessSnapshot requireDraftRead(UUID actorId, UUID familyId) {
        return snapshot(read(actorId, familyId, FamilyPermission.START_ANALYSIS, false));
    }

    @Override
    public Set<Grant> requireTransactionRead(UUID actorId, UUID familyId) {
        return Be2Grants.grants(read(actorId, familyId, FamilyPermission.VIEW_FAMILY, false), Be2FinanceAnalysisAccessAdapter::detail);
    }

    @Override
    public AccessSnapshot requireTransferRelease(UUID actorId, UUID familyId) {
        return snapshot(read(actorId, familyId, FamilyPermission.START_ANALYSIS, false));
    }

    /** Inside a transaction this locks the family row until the caller commits (finance-access-api.md §5). */
    @Override
    public AccessSnapshot requireConfirm(UUID actorId, UUID familyId) {
        return snapshot(read(actorId, familyId, FamilyPermission.CONFIRM_ANALYSIS, true));
    }

    @Override
    public Set<Grant> requireConfirmedRead(UUID actorId, UUID familyId) {
        return Be2Grants.grants(read(actorId, familyId, FamilyPermission.VIEW_FAMILY, false),
                g -> g.shareLevelToActor() != ShareLevel.NONE);
    }

    private FinanceAccess read(UUID actorId, UUID familyId, FamilyPermission permission, boolean lockIfInTransaction) {
        try {
            FinanceAccess access = lockIfInTransaction && TransactionSynchronizationManager.isActualTransactionActive()
                    ? finance.getFinanceAccessForUpdate(actorId, familyId)
                    : finance.getFinanceAccess(actorId, familyId);
            if (!permission.allows(access.actorRole())) {
                throw new BusinessException(ErrorCode.FORBIDDEN);
            }
            return access;
        } catch (BusinessException e) {
            throw Be2Grants.translate(e);
        }
    }

    private AccessSnapshot snapshot(FinanceAccess access) {
        Set<String> visibleSubjects = new HashSet<>();
        Map<String, UUID> subjectOwners = new HashMap<>();
        for (GuardianAccess guardian : access.guardians()) {
            for (var source : guardian.allowedSources()) {
                subjectOwners.put(source.subjectKey(), guardian.guardianId());
                if (detail(guardian)) {
                    visibleSubjects.add(source.subjectKey());
                }
            }
        }
        Map<UUID, String> names = storage(() -> repository.displayNames(List.copyOf(new HashSet<>(subjectOwners.values()))));
        Map<String, String> guardianNames = new HashMap<>();
        subjectOwners.forEach((subject, owner) -> {
            if (names.containsKey(owner)) {
                guardianNames.put(subject, names.get(owner));
            }
        });
        return new AccessSnapshot(access.accessVersion(), access.guardians().size(), restricted(access),
                visibleSubjects, guardianNames);
    }

    /** A collecting guardian left some of their own mapped Mock connections out of the consent (BE2 "일부 범위"). */
    private boolean restricted(FinanceAccess access) {
        List<UUID> collecting = access.guardians().stream().filter(GuardianAccess::collectable)
                .map(GuardianAccess::guardianId).toList();
        Set<UUID> allowed = new HashSet<>();
        access.guardians().forEach(g -> g.allowedSources().forEach(s -> allowed.add(s.connectionId())));
        return storage(() -> repository.connectionsOfUsers(collecting, false)).stream()
                .anyMatch(c -> c.subjectKey() != null && !allowed.contains(c.id()));
    }

    private static boolean detail(GuardianAccess guardian) {
        return guardian.shareLevelToActor() == ShareLevel.SELF || guardian.shareLevelToActor() == ShareLevel.DETAIL;
    }

    private static <T> T storage(Supplier<T> query) {
        try {
            return query.get();
        } catch (org.springframework.dao.DataAccessException e) {
            throw Be2Grants.translate(new BusinessException(ErrorCode.UPSTREAM_UNAVAILABLE));
        }
    }
}
