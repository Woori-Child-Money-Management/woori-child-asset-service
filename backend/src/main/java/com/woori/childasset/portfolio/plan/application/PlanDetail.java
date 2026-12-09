package com.woori.childasset.portfolio.plan.application;

import com.woori.childasset.portfolio.recommendation.application.RecommendationResult.ForecastItem;
import com.woori.childasset.portfolio.recommendation.application.RecommendationResult.ScenarioAmounts;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record PlanDetail(UUID planId, UUID goalId, int revision, long monthlyBudgetKrw, long allocatedKrw,
                         long unallocatedKrw, long targetAmountKrw, LocalDate targetDate, Long expectedAmountKrw,
                         Long shortfallKrw, Long surplusKrw, BigDecimal achievementRate, Instant savedAt,
                         String forecastBasis, String forecastScope, ScenarioAmounts scenarios,
                         long registeredAssetsKrw, long securedMaturityAmountKrw, String executionStatus,
                         Map<String, Object> forecastAssumptions, List<PlanItem> items) {
    public record PlanItem(UUID planItemId, String itemStatus, ForecastItem forecast) {}
}
