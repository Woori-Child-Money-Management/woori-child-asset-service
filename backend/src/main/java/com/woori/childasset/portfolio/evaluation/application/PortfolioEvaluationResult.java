package com.woori.childasset.portfolio.evaluation.application;

import com.woori.childasset.portfolio.combination.application.PortfolioCombinationResult.Combination;
import java.math.BigDecimal;
import java.util.List;
import org.jspecify.annotations.Nullable;

public record PortfolioEvaluationResult(List<RankedPortfolio> recommendations, int evaluatedCount,
                                        List<Exclusion> exclusions) {
    public PortfolioEvaluationResult {
        recommendations = List.copyOf(recommendations);
        exclusions = List.copyOf(exclusions);
    }

    public record RankedPortfolio(int rank, EvaluatedPortfolio portfolio) {}

    public record EvaluatedPortfolio(Combination combination, ScenarioAmounts amounts, BigDecimal achievementRatePercent,
                                     long shortfallKrw, long surplusKrw, ScoreDetails scores,
                                     @Nullable Long comparableCostKrw) {}

    public record ScenarioAmounts(long pessimisticKrw, long baseKrw, long optimisticKrw) {}

    public record ScoreDetails(BigDecimal goalAchievement, BigDecimal stability, @Nullable BigDecimal flexibility,
                               BigDecimal liquidity, BigDecimal weightedScore) {}

    public record Exclusion(String candidateKey, ExclusionReason reason) {}

    public enum ExclusionReason {
        INVALID_COMBINATION,
        INVALID_FORECAST,
        INVALID_PRODUCT_SCORES,
        AMOUNT_OVERFLOW
    }
}
