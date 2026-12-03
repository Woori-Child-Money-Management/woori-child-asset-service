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
    public record Confirm(UUID simulationId, Integer expectedDraftVersion) {}
    public sealed interface Confirmation permits Pending, Applied {
        String approvalStatus();
    }
    public record Pending(String approvalStatus, UUID compositionRef, Instant expiresAt) implements Confirmation {
        Pending(UUID ref, Instant expiresAt) {
            this("PENDING", ref, expiresAt);
        }
    }
    public record Applied(String approvalStatus, UUID childId, UUID goalId, UUID planId, int revision)
            implements Confirmation {
        Applied(UUID childId, UUID goalId, UUID planId, int revision) {
            this("APPLIED", childId, goalId, planId, revision);
        }
    }
    public record Child(UUID childId, String displayName, LocalDate birthDate) {}
    public record Budget(List<YearMonth> analysisMonths, Instant confirmedAt, long monthlyAvailableKrw,
                         long householdMonthlyContributionKrw, long remainingKrw, boolean overBudget) {}
    public record Draft(UUID compositionRef, int draftVersion, String status, Child child, Target goal,
                        LocalDate targetDate, UUID confirmedAnalysisId, String approvalStatus, Instant expiresAt,
                        Budget budget) {}
    public record GoalSummary(UUID goalId, UUID childId, String goalName, long targetAmountKrw, LocalDate targetDate,
                              long monthlyBudgetKrw, String status, boolean expired) {}
    public record GoalDetails(GoalSummary goal, PlanSummary currentPlan) {}
    public record PlanSummary(UUID planId, int revision, long confirmedMonthlyContributionKrw) {}
}
