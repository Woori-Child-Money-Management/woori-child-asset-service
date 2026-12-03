package com.woori.childasset.householdfinance.goal;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

public final class InitialPlan {
    private InitialPlan() {}

    public record ChildInput(String displayName, LocalDate birthDate) {}
    public record Target(Long targetAmountKrw, Integer durationMonths, Long monthlyBudgetKrw, String goalName) {}
    public record Create(UUID existingChildId, ChildInput child, Target goal) {}
    public record Edit(Integer expectedDraftVersion, ChildInput child, Target goal) {}
    public record Child(UUID childId, String displayName, LocalDate birthDate) {}
    public record Budget(List<YearMonth> analysisMonths, Instant confirmedAt, long monthlyAvailableKrw,
                         long householdMonthlyContributionKrw, long remainingKrw, boolean overBudget) {}
    public record Draft(UUID compositionRef, int draftVersion, String status, Child child, Target goal,
                        LocalDate targetDate, UUID confirmedAnalysisId, String approvalStatus, Instant expiresAt,
                        Budget budget) {}
}
