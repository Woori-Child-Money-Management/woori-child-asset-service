package com.woori.childasset.portfolio.recommendation.application;

import com.woori.childasset.portfolio.allocation.application.AssetClass;
import com.woori.childasset.portfolio.combination.application.PortfolioCombinationResult;
import com.woori.childasset.portfolio.context.application.RecommendationContext;
import com.woori.childasset.portfolio.evaluation.application.PortfolioEvaluationEngine;
import com.woori.childasset.portfolio.evaluation.application.PortfolioEvaluationResult;
import com.woori.childasset.portfolio.evaluation.application.PortfolioEvaluationResult.RankedPortfolio;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationResult;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationResult.Candidate;
import com.woori.childasset.portfolio.product.application.EffectiveProductConditions.Mode;
import com.woori.childasset.portfolio.recommendation.application.RecommendationResult.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

final class RecommendationResults {
    private static final String FORECAST_BASIS = "PRODUCT_SCENARIOS";

    static RecommendationResult from(UUID runId, RecommendationContext context, Mode mode,
                                     ProductEvaluationResult products, PortfolioCombinationResult combinations,
                                     PortfolioEvaluationResult ranking, Instant expiresAt) {
        var top = ranking.recommendations().stream().map(entry -> candidate(context, mode, entry)).toList();
        var allocation = new EnumMap<AssetClass, Long>(AssetClass.class);
        for (var asset : AssetClass.values()) {
            allocation.put(asset, 0L);
        }
        if (!top.isEmpty()) {
            top.getFirst().items().forEach(item -> allocation.merge(item.assetClass(), item.monthlyAmountKrw(), Long::sum));
        }
        var exclusions = new TreeMap<String, Long>();
        products.exclusions().forEach(exclusion -> exclusions.merge(exclusion.reason(), 1L, Long::sum));
        combinations.exclusions().forEach((reason, count) -> exclusions.merge(reason.name(), count.longValue(), Long::sum));
        ranking.exclusions().forEach(exclusion -> exclusions.merge(exclusion.reason().name(), 1L, Long::sum));
        long budget = context.target().monthlyBudgetKrw();
        long allocated = top.isEmpty() ? 0 : top.getFirst().allocatedKrw();
        return new RecommendationResult(runId, context.target().goalId(), status(products, top),
                context.policyVersionCode(), context.catalog().version(), Integer.toString(context.profile().profileVersion()),
                mode.name(), budget, context.target().targetAmountKrw(), context.target().targetDate(), allocation,
                allocated, budget - allocated, 0, combinations.generatedCount(), ranking.evaluatedCount(), top, exclusions,
                budgetWarnings(context.budgetComparison()), expiresAt, "NEW_CONTRIBUTIONS_ONLY", FORECAST_BASIS, 0, false);
    }

    private static Status status(ProductEvaluationResult products, List<PortfolioCandidate> top) {
        if (top.isEmpty()) {
            return products.candidates().isEmpty() ? Status.NO_ELIGIBLE_PRODUCTS : Status.BLOCKED;
        }
        return top.getFirst().unallocatedKrw() > 0 ? Status.PARTIAL : Status.COMPLETE;
    }

    private static PortfolioCandidate candidate(RecommendationContext context, Mode mode, RankedPortfolio entry) {
        var value = entry.portfolio();
        var combination = value.combination();
        var scores = value.scores();
        var warnings = new ArrayList<>(budgetWarnings(combination.householdBudgetCheck()));
        var allocationReasons = new ArrayList<String>();
        if (combination.unallocatedKrw() > 0) {
            warnings.add("UNALLOCATED_BUDGET");
            allocationReasons.add("PARTIAL_ALLOCATION");
        } else {
            allocationReasons.add("FULL_ALLOCATION");
        }
        var reasons = new RecommendationReason(allocationReasons, List.of("ELIGIBLE_PRODUCT_OPTIONS"),
                List.of("WEIGHTED_PORTFOLIO_SCORE"), context.policyVersionCode());
        return new PortfolioCandidate(UUID.randomUUID(), entry.rank(), scores.weightedScore(),
                new PortfolioMetrics(scores.goalAchievement(), scores.stability(), scores.flexibility(), scores.liquidity()),
                value.amounts().baseKrw(), value.achievementRatePercent(), value.shortfallKrw(),
                new ScenarioAmounts(value.amounts().pessimisticKrw(), value.amounts().baseKrw(), value.amounts().optimisticKrw()),
                combination.items().stream().map(item -> item(item, mode)).toList(), warnings,
                combination.monthlyPaymentKrw(), combination.unallocatedKrw(), value.surplusKrw(), FORECAST_BASIS, true,
                reasons, PortfolioEvaluationEngine.scoringWeights(context.profile().preferenceType(), scores.flexibility() != null));
    }

    private static List<String> budgetWarnings(RecommendationContext.BudgetComparison comparison) {
        return switch (comparison) {
            case EXCEEDS_AVAILABLE -> List.of("HOUSEHOLD_BUDGET_EXCEEDED");
            case UNAVAILABLE -> List.of("HOUSEHOLD_BUDGET_UNAVAILABLE");
            case WITHIN_AVAILABLE -> List.of();
        };
    }

    private static ForecastItem item(Candidate item, Mode mode) {
        var forecast = item.forecast();
        var scores = item.scores();
        var assumptions = new TreeSet<String>();
        assumptions.add(forecast.calculationVersion());
        item.conditions().assumptions().values().forEach(assumption -> assumptions.add(assumption.policyVersion()));
        if (item.conditions().fundReturns() != null) {
            assumptions.add(item.conditions().fundReturns().policyVersion());
        }
        var insurance = item.group().insurance();
        if (item.refundQuote() != null) {
            assumptions.add(item.refundQuote().quoteVersion());
        }
        String paymentMode = insurance != null || "FIXED".equals(item.group().paymentType()) ? "FIXED" : "FLEXIBLE";
        int paymentMonths = insurance == null ? item.group().calculationMonths() : Math.toIntExact(insurance.paymentMonths());
        return new ForecastItem(item.productId(), item.productCode(), item.optionCode(), item.group().assetClass(),
                paymentMode, item.applicableMonthlyKrw(), paymentMonths, forecast.availableOn(), forecast.principalKrw(),
                forecast.baseNetKrw(), new ScenarioAmounts(forecast.pessimisticNetKrw(), forecast.baseNetKrw(),
                forecast.optimisticNetKrw()), new ProductMetrics(scores.stability(), scores.flexibility(),
                scores.returnScore(), scores.liquidity()), scores.wsm(), List.copyOf(assumptions), FORECAST_BASIS, mode.name());
    }

    private RecommendationResults() {}
}
