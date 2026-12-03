package com.woori.childasset.portfolio.combination.application;

import static com.woori.childasset.portfolio.allocation.application.AssetClass.BOND_FUND;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.CASH;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.EQUITY_FUND;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.INSURANCE;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.SAVINGS;
import static com.woori.childasset.portfolio.combination.application.PortfolioCombinationEngine.InsuranceBudgetPolicy.EXCLUDE_IF_NOT_VERIFIED;
import static com.woori.childasset.portfolio.combination.application.PortfolioCombinationEngine.InsuranceBudgetPolicy.REPORT_ONLY;
import static com.woori.childasset.portfolio.context.application.RecommendationContext.BudgetComparison.EXCEEDS_AVAILABLE;
import static com.woori.childasset.portfolio.context.application.RecommendationContext.BudgetComparison.UNAVAILABLE;
import static com.woori.childasset.portfolio.context.application.RecommendationContext.BudgetComparison.WITHIN_AVAILABLE;
import static org.assertj.core.api.Assertions.assertThat;

import com.woori.childasset.portfolio.allocation.application.AllocationResult;
import com.woori.childasset.portfolio.allocation.application.AllocationResult.RiskAmounts;
import com.woori.childasset.portfolio.allocation.application.AssetClass;
import com.woori.childasset.portfolio.combination.application.PortfolioCombinationResult.Combination;
import com.woori.childasset.portfolio.combination.application.PortfolioCombinationResult.ExclusionReason;
import com.woori.childasset.portfolio.context.application.RecommendationContext.BudgetBasis;
import com.woori.childasset.portfolio.context.application.RecommendationContext.HouseholdBudget;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationResult;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationResult.AssetAllocation;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationResult.Candidate;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationResult.ComparisonGroup;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PortfolioCombinationEngineTest {
    private static final AllocationResult.PolicyVersion POLICY =
            new AllocationResult.PolicyVersion(id(1000), "v5.2", "test-hash");
    private static final RiskAmounts NO_REDUCTION = new RiskAmounts(1_000L, 1_000L, 1_000L, 1_000L);
    private final PortfolioCombinationEngine engine = new PortfolioCombinationEngine();

    @Test
    void skipsZeroAllocationsAndKeepsOptionRemainderAlongsideCommonUnallocatedAmount() {
        var savings = candidate(SAVINGS, 1, 1, 100, 80, 12, null);
        var equity = candidate(EQUITY_FUND, 2, 2, 50, 50, 12, 4);
        var cash = candidate(CASH, 3, 3, 1, 1, 12, null);
        var evaluation = evaluated(160, 10, Map.of(SAVINGS, 100L, EQUITY_FUND, 50L, CASH, 0L),
                household(130L, 0L, 0L), savings, equity, cash);

        var result = engine.generate(allocated(160, NO_REDUCTION), evaluation, EXCEEDS_AVAILABLE, REPORT_ONLY);

        assertThat(result.generatedCount()).isOne();
        assertThat(result.excludedCount()).isZero();
        assertThat(result.combinations()).singleElement().satisfies(combination -> {
            assertThat(combination.items()).containsExactly(savings, equity);
            assertThat(combination.monthlyPaymentKrw()).isEqualTo(130);
            assertThat(combination.unallocatedKrw()).isEqualTo(30);
            assertThat(combination.householdBudgetCheck()).isEqualTo(WITHIN_AVAILABLE);
            assertThat(combination.candidateKey()).matches("[0-9a-f]{64}");
        });
    }

    @Test
    void returnsNoCombinationsWhenAnActiveAssetIsMissingCandidatesOrNoAssetsAreActive() {
        var savings = candidate(SAVINGS, 1, 1, 100, 80, 12, null);
        var missing = evaluated(150, 0, Map.of(SAVINGS, 100L, BOND_FUND, 50L), null, savings);
        var inactive = evaluated(150, 150, Map.of(SAVINGS, 0L), null);

        var result = engine.generate(allocated(150, NO_REDUCTION), missing, UNAVAILABLE, REPORT_ONLY);
        assertThat(result.missingCandidateAssets()).containsExactly(BOND_FUND);
        assertThat(result.combinations()).isEmpty();
        assertThat(result.generatedCount()).isZero();
        assertThat(engine.generate(allocated(150, NO_REDUCTION), inactive, UNAVAILABLE, REPORT_ONLY)
                .combinations()).isEmpty();
    }

    @Test
    void selectsByComparisonGroupAndKeepsF04RankWithinTheGroup() {
        var higherRiskFirst = candidate(EQUITY_FUND, 1, 1, 100, 100, 12, 2);
        var higherRiskSecond = candidate(EQUITY_FUND, 2, 2, 100, 100, 12, 2);
        var lowerRiskFirst = candidate(EQUITY_FUND, 4, 4, 100, 100, 12, 5);
        var lowerRiskSecond = candidate(EQUITY_FUND, 3, 3, 100, 100, 12, 5);
        var allocation = allocated(100, NO_REDUCTION);
        var amounts = Map.of(EQUITY_FUND, 100L);
        var evaluation = evaluated(100, 0, amounts, null,
                higherRiskFirst, higherRiskSecond, lowerRiskFirst, lowerRiskSecond);
        var reordered = evaluated(100, 0, amounts, null,
                lowerRiskFirst, lowerRiskSecond, higherRiskFirst, higherRiskSecond);

        var result = engine.generate(allocation, evaluation, UNAVAILABLE, REPORT_ONLY);

        assertThat(result.combinations()).extracting(combination -> combination.items().getFirst())
                .containsExactly(lowerRiskFirst, higherRiskFirst, lowerRiskSecond);
        assertThat(result.combinations()).extracting(Combination::candidateKey)
                .containsExactlyElementsOf(engine.generate(allocation, reordered, UNAVAILABLE, REPORT_ONLY)
                        .combinations().stream().map(Combination::candidateKey).toList());
    }

    @Test
    void generatesUpTo243CombinationsWithFiveActiveAssets() {
        var candidates = new ArrayList<Candidate>();
        var amounts = new EnumMap<AssetClass, Long>(AssetClass.class);
        int id = 0;
        for (var asset : AssetClass.values()) {
            amounts.put(asset, 100L);
            for (int option = 0; option < 3; option++) {
                id++;
                candidates.add(candidate(asset, id, id, 100, 100, 12, null));
            }
        }
        var result = engine.generate(allocated(500, NO_REDUCTION),
                evaluated(500, 0, amounts, household(500L, 0L, 0L), candidates.toArray(Candidate[]::new)),
                WITHIN_AVAILABLE, EXCLUDE_IF_NOT_VERIFIED);

        assertThat(result.generatedCount()).isEqualTo(243);
        assertThat(result.combinations()).hasSize(243).extracting(Combination::candidateKey).doesNotHaveDuplicates();
        assertThat(result.exclusions()).isEmpty();
    }

    @Test
    void excludesDuplicateProductsDuplicateCombinationsAndRiskViolations() {
        var savings = candidate(SAVINGS, 1, 1, 100, 100, 12, null);
        var duplicateProduct = candidate(EQUITY_FUND, 1, 2, 100, 80, 12, 4);
        var capped = candidate(EQUITY_FUND, 3, 3, 100, 80, 12, 4);
        var tooRisky = candidate(EQUITY_FUND, 4, 4, 100, 81, 12, 4);
        var result = engine.generate(allocated(200, new RiskAmounts(80, 80, 0, 80)),
                evaluated(200, 0, Map.of(SAVINGS, 100L, EQUITY_FUND, 100L), null,
                        savings, savings, duplicateProduct, capped, tooRisky),
                UNAVAILABLE, REPORT_ONLY);

        assertThat(result.generatedCount()).isEqualTo(6);
        assertThat(result.excludedCount()).isEqualTo(5);
        assertThat(result.exclusions()).containsExactlyInAnyOrderEntriesOf(Map.of(
                ExclusionReason.DUPLICATE_PRODUCT, 2, ExclusionReason.DUPLICATE_COMBINATION, 1,
                ExclusionReason.RISK_LIMIT_EXCEEDED, 2));
        assertThat(result.combinations()).singleElement()
                .satisfies(combination -> assertThat(combination.items()).containsExactly(savings, capped));
    }

    @Test
    void rejectsCandidatesThatDoNotMatchTheFinalAllocationOrTheGoalBudget() {
        var savings = candidate(SAVINGS, 1, 1, 100, 80, 12, null);
        var wrongAssignment = evaluated(110, 0, Map.of(SAVINGS, 110L), null, savings);
        var wrongBudget = evaluated(90, 0, Map.of(SAVINGS, 100L), null, savings);

        assertThat(engine.generate(allocated(110, NO_REDUCTION), wrongAssignment, UNAVAILABLE, REPORT_ONLY).exclusions())
                .containsEntry(ExclusionReason.ALLOCATION_MISMATCH, 1);
        assertThat(engine.generate(allocated(90, NO_REDUCTION), wrongBudget, UNAVAILABLE, REPORT_ONLY).exclusions())
                .containsEntry(ExclusionReason.GOAL_BUDGET_MISMATCH, 1);
    }

    @Test
    void reportsHouseholdBudgetPerCombinationAndCanExcludeInsuranceCombinations() {
        var low = candidate(SAVINGS, 1, 1, 100, 80, 12, null);
        var high = candidate(SAVINGS, 2, 2, 100, 81, 12, null);
        var insurance = candidate(INSURANCE, 3, 3, 20, 20, 120, null);
        var allocation = allocated(120, NO_REDUCTION);
        var amounts = Map.of(SAVINGS, 100L, INSURANCE, 20L);
        var evaluation = evaluated(120, 0, amounts, household(150L, 30L, 20L), low, high, insurance);

        var strict = engine.generate(allocation, evaluation, WITHIN_AVAILABLE, EXCLUDE_IF_NOT_VERIFIED);
        assertThat(strict.combinations()).singleElement().satisfies(combination -> {
            assertThat(combination.monthlyPaymentKrw()).isEqualTo(100);
            assertThat(combination.householdBudgetCheck()).isEqualTo(WITHIN_AVAILABLE);
        });
        assertThat(strict.exclusions()).containsEntry(ExclusionReason.INSURANCE_HOUSEHOLD_BUDGET_EXCEEDED, 1);
        assertThat(engine.generate(allocation, evaluation, WITHIN_AVAILABLE, REPORT_ONLY).combinations())
                .extracting(Combination::householdBudgetCheck).containsExactly(WITHIN_AVAILABLE, EXCEEDS_AVAILABLE);

        var missing = evaluated(120, 0, amounts, household(150L, 30L, null), low, insurance);
        assertThat(engine.generate(allocation, missing, WITHIN_AVAILABLE, EXCLUDE_IF_NOT_VERIFIED).exclusions())
                .containsEntry(ExclusionReason.INSURANCE_HOUSEHOLD_BUDGET_UNAVAILABLE, 1);
        assertThat(engine.generate(allocation, evaluation, UNAVAILABLE, EXCLUDE_IF_NOT_VERIFIED).exclusions())
                .containsEntry(ExclusionReason.INSURANCE_HOUSEHOLD_BUDGET_UNAVAILABLE, 2);

        var withoutInsurance = evaluated(120, 20, Map.of(SAVINGS, 100L), household(10L, 0L, 0L), low);
        assertThat(engine.generate(allocation, withoutInsurance, EXCEEDS_AVAILABLE, EXCLUDE_IF_NOT_VERIFIED)
                .combinations()).extracting(Combination::householdBudgetCheck).containsExactly(EXCEEDS_AVAILABLE);
    }

    private static AllocationResult allocated(long budget, RiskAmounts limits) {
        return new AllocationResult(POLICY, budget, Map.of(), Map.of(), 0,
                new AllocationResult.RiskCaps(100, 100, 100, 100), limits);
    }

    private static ProductEvaluationResult evaluated(long budget, long unallocated, Map<AssetClass, Long> amounts,
                                                     HouseholdBudget household, Candidate... candidates) {
        var assignments = new EnumMap<AssetClass, AssetAllocation>(AssetClass.class);
        amounts.forEach((asset, amount) -> assignments.put(asset, new AssetAllocation(amount, 0, 0, amount)));
        return new ProductEvaluationResult(ProductEvaluationResult.Status.COMPLETED, POLICY, budget, assignments,
                unallocated, household, List.of(candidates), List.of());
    }

    private static Candidate candidate(AssetClass asset, int product, int option, long assigned, long monthly,
                                       int term, Integer riskGrade) {
        return new Candidate(id(product), id(option), "product-" + product, "option-" + option,
                assigned, monthly, assigned - monthly,
                new ComparisonGroup(asset, "MONTHLY", term, riskGrade, null), null,
                ProductEvaluationResult.BudgetCheck.NOT_APPLICABLE, ProductEvaluationResult.FutureCashflow.NOT_APPLICABLE,
                null, null, null);
    }

    private static HouseholdBudget household(long available, Long confirmed, Long other) {
        return new HouseholdBudget(available, YearMonth.of(2026, 12), BudgetBasis.BEFORE_SERVICE_PAYMENTS,
                "test", confirmed, other);
    }

    private static UUID id(int value) {
        return new UUID(0, value);
    }
}
