package com.woori.childasset.portfolio.combination.application;

import com.woori.childasset.portfolio.allocation.application.AssetClass;
import com.woori.childasset.portfolio.context.application.RecommendationContext.BudgetComparison;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationResult.Candidate;
import java.util.List;
import java.util.Map;
import java.util.Set;

public record PortfolioCombinationResult(List<Combination> combinations, int generatedCount,
                                         Map<ExclusionReason, Integer> exclusions,
                                         Set<AssetClass> missingCandidateAssets) {
    public PortfolioCombinationResult {
        combinations = List.copyOf(combinations);
        exclusions = Map.copyOf(exclusions);
        missingCandidateAssets = Set.copyOf(missingCandidateAssets);
    }

    public int excludedCount() {
        return generatedCount - combinations.size();
    }

    public enum ExclusionReason {
        ALLOCATION_MISMATCH,
        GOAL_BUDGET_MISMATCH,
        RISK_LIMIT_EXCEEDED,
        DUPLICATE_PRODUCT,
        DUPLICATE_COMBINATION,
        INSURANCE_HOUSEHOLD_BUDGET_EXCEEDED,
        INSURANCE_HOUSEHOLD_BUDGET_UNAVAILABLE
    }

    public record Combination(String candidateKey, List<Candidate> items, long monthlyPaymentKrw,
                              long unallocatedKrw, BudgetComparison householdBudgetCheck) {
        public Combination {
            items = List.copyOf(items);
        }
    }
}
