package com.woori.childasset.householdfinance.goal;

import java.util.List;
import java.util.UUID;

import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService;
import com.woori.childasset.householdfinance.goal.ChildRepository.ChildSummary;

public final class ChildService {
    private final ChildReadAccess access;
    private final FinanceAnalysisService financeAnalysis;
    private final ChildRepository children;

    public ChildService(ChildReadAccess access, FinanceAnalysisService financeAnalysis, ChildRepository children) {
        this.access = access;
        this.financeAnalysis = financeAnalysis;
        this.children = children;
    }

    public List<ChildSummary> listRegistered(UUID actorId, UUID familyId) {
        requireChildRead(actorId, familyId);
        if (financeAnalysis.latestConfirmed(actorId, familyId).isEmpty()) {
            throw new ChildListFailure(FailureCode.NO_ACCESSIBLE_CONFIRMED);
        }
        var registered = List.copyOf(children.findRegisteredByFamilyId(familyId));
        requireChildRead(actorId, familyId);
        return registered;
    }

    private void requireChildRead(UUID actorId, UUID familyId) {
        if (!access.allowed(actorId, familyId)) {
            throw new ChildListFailure(FailureCode.FORBIDDEN);
        }
    }

    @FunctionalInterface
    public interface ChildReadAccess {
        // Check active family membership and the child-list permission. Propagate dependency failures.
        boolean allowed(UUID actorId, UUID familyId);
    }

    enum FailureCode { FORBIDDEN, NO_ACCESSIBLE_CONFIRMED }

    static final class ChildListFailure extends RuntimeException {
        private final FailureCode code;

        ChildListFailure(FailureCode code) {
            super(code.name());
            this.code = code;
        }

        FailureCode code() {
            return code;
        }
    }
}
