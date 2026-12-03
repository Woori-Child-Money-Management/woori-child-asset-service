package com.woori.childasset.householdfinance.analysis;

import java.time.YearMonth;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Availability;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Result;
import com.woori.childasset.householdfinance.analysis.TransactionPreprocessor.Entry;

public record AnalysisDraft(UUID analysisId, UUID familyId, int draftVersion, Availability availabilityCode,
                            List<YearMonth> analysisMonths, ScopeSummary scopeSummary,
                            List<ReviewGroup> reviewGroups, List<String> warnings,
                            Result collection, List<GroupMembership> memberships, List<Entry> entries) {
    public enum Category {
        INCOME, FIXED_EXPENSE;

        String anonymousLabel() {
            return this == INCOME ? "소득 항목" : "지출 항목";
        }
    }
    public enum Classification { INCLUDED, EXCLUDED, REVIEW_REQUIRED }
    public enum DecisionMode { INCLUDE_OR_EXCLUDE, EXCLUDE_ONLY, LOCKED, RELEASE_TRANSFER }

    public record ScopeSummary(int participatingGuardianCount, boolean partialScope) {}

    public record ReviewGroup(UUID groupId, Category category, String label, Classification classification,
                              DecisionMode decisionMode, List<String> reasonCodes, int itemCount, Long totalKrw,
                              UUID transferId) {
        ReviewGroup withoutDetails() {
            return new ReviewGroup(groupId, category, category.anonymousLabel(), classification, decisionMode,
                    reasonCodes, itemCount, null, transferId);
        }
    }

    record ReviewItem(UUID itemId, TransactionPreprocessor.SourceRef source) {}
    record GroupMembership(UUID groupId, List<ReviewItem> items) {}

    AnalysisDraft restrictLabels(Set<String> visibleSubjects) {
        var hiddenGroups = new HashSet<UUID>();
        for (var membership : memberships) {
            if (membership.items().stream().anyMatch(item -> !visibleSubjects.contains(item.source().subject()))) {
                hiddenGroups.add(membership.groupId());
            }
        }
        if (hiddenGroups.isEmpty()) {
            return this;
        }
        var visibleGroups = reviewGroups.stream()
                .map(group -> hiddenGroups.contains(group.groupId()) ? group.withoutDetails() : group).toList();
        return new AnalysisDraft(analysisId, familyId, draftVersion, availabilityCode, analysisMonths, scopeSummary,
                visibleGroups, warnings, collection, memberships, entries);
    }
}
