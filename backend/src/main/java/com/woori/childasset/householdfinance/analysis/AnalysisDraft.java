package com.woori.childasset.householdfinance.analysis;

import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Availability;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Result;

public record AnalysisDraft(UUID analysisId, UUID familyId, Availability availabilityCode,
                            List<YearMonth> analysisMonths, ScopeSummary scopeSummary,
                            List<ReviewGroup> reviewGroups, List<String> warnings,
                            Result collection, List<GroupMembership> memberships) {
    public enum Category { INCOME, FIXED_EXPENSE }
    public enum Classification { INCLUDED, EXCLUDED, REVIEW_REQUIRED }
    public enum DecisionMode { INCLUDE_OR_EXCLUDE, EXCLUDE_ONLY, LOCKED, RELEASE_TRANSFER }

    public record ScopeSummary(int participatingGuardianCount, boolean partialScope) {}

    public record ReviewGroup(UUID groupId, Category category, String label, Classification classification,
                              DecisionMode decisionMode, List<String> reasonCodes, int itemCount, Long totalKrw,
                              UUID transferId) {}

    record GroupMembership(UUID groupId, List<TransactionPreprocessor.SourceRef> sources) {}
}
