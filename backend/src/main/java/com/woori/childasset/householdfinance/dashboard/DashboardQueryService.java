package com.woori.childasset.householdfinance.dashboard;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.ConfirmedAnalysis;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService;
import com.woori.childasset.householdfinance.dashboard.Dashboard.AchievementStatus;
import com.woori.childasset.householdfinance.dashboard.Dashboard.ChildPlanCard;
import com.woori.childasset.householdfinance.dashboard.Dashboard.ChildPlanDetail;
import com.woori.childasset.householdfinance.dashboard.Dashboard.FinanceSummary;
import com.woori.childasset.householdfinance.dashboard.Dashboard.Forecast;
import com.woori.childasset.householdfinance.dashboard.Dashboard.Household;
import com.woori.childasset.householdfinance.dashboard.Dashboard.PlanItem;
import com.woori.childasset.householdfinance.dashboard.Dashboard.ReviewEvent;
import com.woori.childasset.householdfinance.goal.GoalStore;
import com.woori.childasset.householdfinance.goal.GoalStore.CurrentPlan;
import com.woori.childasset.householdfinance.goal.GoalStore.StoredGoal;
import com.woori.childasset.householdfinance.goal.InitialPlan.Child;
import com.woori.childasset.householdfinance.goal.InitialPlan.GoalSummary;

public final class DashboardQueryService {
    private final Access access;
    private final FinanceAnalysisService finance;
    private final GoalStore goals;
    private final CurrentPortfolios portfolios;
    private final ReviewEvents events;
    private final Clock clock;

    public DashboardQueryService(Access access, FinanceAnalysisService finance, GoalStore goals,
                                 CurrentPortfolios portfolios, ReviewEvents events, Clock clock) {
        this.access = access;
        this.finance = finance;
        this.goals = goals;
        this.portfolios = portfolios;
        this.events = events;
        this.clock = clock;
    }

    public Household household(UUID actor, UUID family) {
        var analysis = authorizedAnalysis(actor, family);
        return goals.inFamily(family, state -> {
            var cards = new ArrayList<ChildPlanCard>();
            long contribution = 0;
            for (var child : state.registeredChildren()) {
                var card = planFor(family, child, state.findActiveGoal(child.childId())).card();
                cards.add(card);
                if (card.confirmedMonthlyContributionKrw() != null) {
                    contribution = Math.addExact(contribution, card.confirmedMonthlyContributionKrw());
                }
            }
            var summary = new FinanceSummary(analysis.analysisId(), analysis.analysisMonths(), analysis.confirmedAt(),
                    analysis.monthlyAvgIncomeKrw(), analysis.monthlyAvgFixedExpenseKrw(), analysis.monthlyAvailableKrw());
            long remaining = Math.subtractExact(summary.monthlyAvailableKrw(), contribution);
            var activeEvent = events.findActive(actor, family).orElse(null);
            requireCurrentAnalysis(actor, family, analysis);
            return new Household(summary, contribution, remaining, remaining < 0, cards, activeEvent);
        });
    }

    public ChildPlanDetail child(UUID actor, UUID family, UUID childId) {
        var analysis = authorizedAnalysis(actor, family);
        return goals.inFamily(family, state -> {
            var child = state.findChild(childId)
                    .orElseThrow(() -> new DashboardFailure(DashboardFailure.Code.NOT_FOUND));
            var current = planFor(family, child, state.findActiveGoal(childId));
            var card = current.card();
            var items = current.items().stream().map(item -> toPlanItem(item, card.confirmedMonthlyContributionKrw()))
                    .toList();
            requireCurrentAnalysis(actor, family, analysis);
            return new ChildPlanDetail(card, items);
        });
    }

    private static PlanItem toPlanItem(Product item, long total) {
        BigDecimal percent = total == 0 ? BigDecimal.ZERO.setScale(1)
                : BigDecimal.valueOf(item.monthlyAmountKrw()).movePointRight(2)
                        .divide(BigDecimal.valueOf(total), 1, RoundingMode.HALF_UP);
        return new PlanItem(item.productId(), item.productName(), item.assetClass(), item.providerName(),
                item.monthlyAmountKrw(), percent, item.termMonths(), item.description(), item.preferentialTerms());
    }

    private ConfirmedAnalysis authorizedAnalysis(UUID actor, UUID family) {
        if (!access.canRead(actor, family)) {
            throw new DashboardFailure(DashboardFailure.Code.FORBIDDEN);
        }
        return finance.latestConfirmed(actor, family)
                .orElseThrow(() -> new DashboardFailure(DashboardFailure.Code.NO_ACCESSIBLE_CONFIRMED));
    }

    private void requireCurrentAnalysis(UUID actor, UUID family, ConfirmedAnalysis original) {
        if (!original.analysisId().equals(authorizedAnalysis(actor, family).analysisId())) {
            throw new DashboardFailure(DashboardFailure.Code.STALE_CONTEXT);
        }
    }

    private ChildPlan planFor(UUID family, Child child, Optional<StoredGoal> activeGoal) {
        if (activeGoal.isEmpty()) {
            return new ChildPlan(new ChildPlanCard(child.childId(), child.displayName(), null, null, null, null, null),
                    List.of());
        }
        var goal = activeGoal.get();
        var input = goal.input();
        if (!child.childId().equals(input.child().childId()) || goal.deactivatedAt() != null) {
            throw dataConflict();
        }
        var plan = portfolios.findCurrent(family, input.goalId()).orElseThrow(DashboardQueryService::dataConflict);
        if (!input.goalId().equals(plan.goalId()) || !goal.planId().equals(plan.planId()) || plan.revision() < 1
                || plan.forecast() == null || plan.items().stream().anyMatch(Product::missingRequiredFields)) {
            throw dataConflict();
        }
        var summary = new GoalSummary(input.goalId(), child.childId(), input.target().goalName(),
                input.target().targetAmountKrw(), input.targetDate(), input.target().monthlyBudgetKrw(),
                "ACTIVE", LocalDate.now(clock).isAfter(input.targetDate()));
        var card = new ChildPlanCard(child.childId(), child.displayName(), summary, plan.planId(),
                plan.revision(), totalContribution(plan), forecastFor(summary, plan.forecast()));
        return new ChildPlan(card, plan.items());
    }

    private static long totalContribution(Portfolio plan) {
        try {
            return new CurrentPlan(plan.planId(), plan.revision(),
                    plan.items().stream().map(Product::monthlyAmountKrw).toList()).totalMonthlyContributionKrw();
        } catch (IllegalArgumentException | ArithmeticException exception) {
            throw dataConflict();
        }
    }

    private static Forecast forecastFor(GoalSummary goal, BaseForecast base) {
        var expected = base.expectedAmountKrw();
        var shortfall = base.shortfallKrw();
        if (base.targetAmountKrw() != goal.targetAmountKrw() || !goal.targetDate().equals(base.targetDate())
                || (expected == null) != (shortfall == null)
                || (expected != null && (expected < 0 || shortfall < 0))) {
            throw dataConflict();
        }
        var status = shortfall == null ? AchievementStatus.UNAVAILABLE
                : shortfall == 0 ? AchievementStatus.EXPECTED_TO_MEET : AchievementStatus.EXPECTED_SHORTFALL;
        return new Forecast(base.targetAmountKrw(), base.targetDate(), expected, shortfall, status);
    }

    private static DashboardFailure dataConflict() {
        return new DashboardFailure(DashboardFailure.Code.DATA_CONFLICT);
    }

    @FunctionalInterface
    public interface Access {
        boolean canRead(UUID actorId, UUID familyId);
    }

    @FunctionalInterface
    public interface CurrentPortfolios {
        // A07 supplies one committed revision including its own items and BASE forecast.
        // Empty means the plan is missing. Dependency failures must propagate.
        Optional<Portfolio> findCurrent(UUID familyId, UUID goalId);
    }

    @FunctionalInterface
    public interface ReviewEvents {
        // BE4 filters to an active event visible to the actor in this family. Empty means no active event.
        Optional<ReviewEvent> findActive(UUID actorId, UUID familyId);
    }

    public record Portfolio(UUID goalId, UUID planId, int revision, List<Product> items, BaseForecast forecast) {
        public Portfolio {
            items = List.copyOf(items);
        }
    }

    public record Product(UUID productId, String productName, String assetClass, String providerName,
                          long monthlyAmountKrw, Integer termMonths, String description, String preferentialTerms) {
        private boolean missingRequiredFields() {
            return productId == null || productName == null || productName.isBlank() || assetClass == null
                    || assetClass.isBlank() || providerName == null || providerName.isBlank();
        }
    }

    public record BaseForecast(long targetAmountKrw, LocalDate targetDate, Long expectedAmountKrw, Long shortfallKrw) {}

    private record ChildPlan(ChildPlanCard card, List<Product> items) {}
}
