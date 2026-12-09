package com.woori.childasset.portfolio.adjustment.application;

import com.woori.childasset.portfolio.allocation.application.AssetClass;
import com.woori.childasset.portfolio.recommendation.application.RecommendationResult.ForecastItem;
import com.woori.childasset.portfolio.recommendation.application.RecommendationResult.ScenarioAmounts;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record PortfolioAdjustmentResult(
        UUID simulationId, UUID goalId, Status status, boolean canConfirm,
        long monthlyBudgetKrw, long allocatedKrw, long validAllocatedKrw, long unallocatedKrw, long overBudgetKrw,
        Map<AssetClass, Long> allocation, List<ForecastItem> items, List<DraftRow> draftRows,
        Long expectedAmountKrw, long previewExpectedAmountKrw, boolean isPartialPreview, BigDecimal achievementRate,
        Long shortfallKrw, Long surplusKrw, ScenarioAmounts scenarios, List<Violation> violations,
        List<String> warnings, Instant expiresAt, Long clientRevision, String policyVersion,
        String catalogVersion, String profileVersion, String forecastBasis, String forecastScope,
        long registeredAssetsKrw, long securedMaturityAmountKrw) {
    public enum Status { VALID, INVALID }
    public enum RowStatus { VALID, INVALID, NOT_SELECTED }

    public record DraftRow(UUID productId, String optionCode, long monthlyAmountKrw, int paymentMonths,
                           boolean selected, RowStatus validationStatus, boolean includedInTotals,
                           ForecastItem forecast, List<Violation> violations) {}

    public record Violation(String code, String message, UUID productId, String field) {}
}
