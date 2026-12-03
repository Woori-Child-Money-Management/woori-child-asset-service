package com.woori.childasset.portfolio.evaluation.application;

import com.woori.childasset.portfolio.allocation.application.AllocationResult.PolicyVersion;
import com.woori.childasset.portfolio.allocation.application.AssetClass;
import com.woori.childasset.portfolio.context.application.RecommendationContext.HouseholdBudget;
import com.woori.childasset.portfolio.product.application.EffectiveProductConditions;
import com.woori.childasset.portfolio.product.application.ProductSnapshot.RefundQuote;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record ProductEvaluationResult(Status status, PolicyVersion policy, long monthlyBudgetKrw,
                                      Map<AssetClass, AssetAllocation> allocations, long unallocatedKrw,
                                      @Nullable HouseholdBudget householdBudget, List<Candidate> candidates,
                                      List<Exclusion> exclusions) {
    public ProductEvaluationResult {
        allocations = Map.copyOf(allocations);
        candidates = List.copyOf(candidates);
        exclusions = List.copyOf(exclusions);
    }

    public enum Status { COMPLETED, PARTIAL, BLOCKED }

    public enum BudgetCheck { NOT_APPLICABLE, RECHECK_ACTUAL_COMBINATION }

    public enum FutureCashflow { NOT_APPLICABLE, UNAVAILABLE, SUFFICIENT, SHORTFALL }

    public record AssetAllocation(long initialKrw, long receivedFallbackKrw, long movedOutKrw,
                                  long evaluationKrw) {}

    public record ComparisonGroup(AssetClass assetClass, String paymentType, int calculationMonths,
                                  @Nullable Integer riskGrade, @Nullable InsuranceComparison insurance) {}

    public record InsuranceComparison(long monthlyKrw, java.time.LocalDate targetDate, long paymentMonths,
                                      String currency, String taxBasis, String guaranteeScenario) {}

    public record Scores(BigDecimal stability, @Nullable BigDecimal flexibility, BigDecimal returnScore,
                         BigDecimal liquidity, BigDecimal wsm) {}

    public record Candidate(UUID productId, UUID optionId, String productCode, String optionCode,
                            long allocationKrw, long applicableMonthlyKrw,
                            long remainderKrw, ComparisonGroup group, Scores scores, BudgetCheck budgetCheck,
                            FutureCashflow futureCashflow,
                            EffectiveProductConditions conditions,
                            @Nullable RefundQuote refundQuote, ProductForecastCalculator.Forecast forecast) {}

    public record Exclusion(UUID productId, UUID optionId, long evaluatedMonthlyKrw, String reason) {}
}
