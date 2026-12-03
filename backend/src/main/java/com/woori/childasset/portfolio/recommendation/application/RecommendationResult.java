package com.woori.childasset.portfolio.recommendation.application;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.woori.childasset.portfolio.allocation.application.AssetClass;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record RecommendationResult(
        UUID runId, UUID goalId, Status status, String policyVersion, String catalogVersion,
        String profileVersion, String mode, long monthlyBudgetKrw, long targetAmountKrw, LocalDate targetDate,
        Map<AssetClass, Long> allocation, long allocatedKrw, long unallocatedKrw, long overBudgetKrw,
        int generatedCount, int validCount, List<PortfolioCandidate> topPortfolios,
        Map<String, Long> excludedCounts, List<String> warnings, Instant expiresAt,
        String forecastScope, String forecastBasis, long registeredAssetsKrw, boolean expired) {

    public enum Status { COMPLETE, PARTIAL, NO_ELIGIBLE_PRODUCTS, BLOCKED }

    public RecommendationResult asOf(Instant now) {
        if (now.isBefore(expiresAt) || expired) {
            return this;
        }
        return new RecommendationResult(runId, goalId, status, policyVersion, catalogVersion, profileVersion, mode,
                monthlyBudgetKrw, targetAmountKrw, targetDate, allocation, allocatedKrw, unallocatedKrw, overBudgetKrw,
                generatedCount, validCount, topPortfolios.stream().map(PortfolioCandidate::expired).toList(),
                excludedCounts, warnings, expiresAt, forecastScope, forecastBasis, registeredAssetsKrw, true);
    }

    public record PortfolioCandidate(
            UUID candidateId, int rank, BigDecimal score, PortfolioMetrics metrics, long expectedAmountKrw,
            BigDecimal achievementRate, long shortfallKrw, ScenarioAmounts scenarios, List<ForecastItem> items,
            List<String> warnings, long allocatedKrw, long unallocatedKrw, long surplusKrw, String forecastBasis,
            boolean canApply, RecommendationReason recommendationReasons, Map<String, Integer> weights) {

        private PortfolioCandidate expired() {
            return new PortfolioCandidate(candidateId, rank, score, metrics, expectedAmountKrw, achievementRate,
                    shortfallKrw, scenarios, items, warnings, allocatedKrw, unallocatedKrw, surplusKrw, forecastBasis,
                    false, recommendationReasons, weights);
        }
    }

    public record ForecastItem(
            UUID productId, String catalogKey, String optionCode, AssetClass assetClass, String paymentMode,
            long monthlyAmountKrw, int paymentMonths, LocalDate receiptDate, long principalKrw,
            long expectedReceiptKrw, ScenarioAmounts scenarios, ProductMetrics productMetrics, BigDecimal productScore,
            List<String> assumptionRefs, String forecastBasis, String dataMode) {}

    public record PortfolioMetrics(@JsonProperty("G") BigDecimal goal, @JsonProperty("S") BigDecimal stability,
                                   @JsonProperty("F") BigDecimal flexibility, @JsonProperty("L") BigDecimal liquidity) {}

    public record ProductMetrics(@JsonProperty("S") BigDecimal stability, @JsonProperty("F") BigDecimal flexibility,
                                 @JsonProperty("R") BigDecimal returnScore, @JsonProperty("L") BigDecimal liquidity) {}

    public record ScenarioAmounts(long pessimistic, long base, long optimistic) {}

    public record RecommendationReason(List<String> allocationReasonCodes, List<String> productReasonCodes,
                                       List<String> rankingReasonCodes, String policyVersion) {}
}
