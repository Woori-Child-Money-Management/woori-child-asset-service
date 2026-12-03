package com.woori.childasset.householdfinance.dashboard;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import com.woori.childasset.householdfinance.goal.InitialPlan.GoalSummary;

public final class Dashboard {
    private Dashboard() {}

    public record Household(FinanceSummary financeSummary, long householdMonthlyContributionKrw,
                            long remainingKrw, boolean overBudget, List<ChildPlanCard> children,
                            ReviewEvent activeReviewEvent) {
        public Household {
            children = List.copyOf(children);
        }
    }

    public record FinanceSummary(UUID analysisId, List<YearMonth> analysisMonths, Instant confirmedAt,
                                 long monthlyAvgIncomeKrw, long monthlyAvgFixedExpenseKrw, long monthlyAvailableKrw) {
        public FinanceSummary {
            analysisMonths = List.copyOf(analysisMonths);
        }
    }

    public record ChildPlanCard(UUID childId, String displayName, GoalSummary goal, UUID planId,
                                Integer revision, Long confirmedMonthlyContributionKrw, Forecast forecast) {}

    public record Forecast(long targetAmountKrw, LocalDate targetDate, Long expectedAmountKrw, Long shortfallKrw,
                           AchievementStatus achievementStatus) {}

    public enum AchievementStatus { EXPECTED_TO_MEET, EXPECTED_SHORTFALL, UNAVAILABLE }

    public record ReviewEvent(UUID eventId, Direction direction, String status, YearMonth detectedMonth) {}

    public enum Direction { INCREASE, DECREASE }
}
