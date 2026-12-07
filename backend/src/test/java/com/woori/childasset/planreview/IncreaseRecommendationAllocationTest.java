package com.woori.childasset.planreview;

import static com.woori.childasset.planreview.IncreaseRecommendationService.additionalAllocations;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.*;
import static org.assertj.core.api.Assertions.*;

import com.woori.childasset.portfolio.allocation.application.AllocationResult;
import com.woori.childasset.portfolio.allocation.application.AllocationResult.PolicyVersion;
import com.woori.childasset.portfolio.allocation.application.AllocationResult.RiskAmounts;
import com.woori.childasset.portfolio.allocation.application.AllocationResult.RiskCaps;
import com.woori.childasset.portfolio.allocation.application.AssetClass;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class IncreaseRecommendationAllocationTest {
    private final AllocationResult policy = new AllocationResult(
            new PolicyVersion(UUID.randomUUID(), "demo", "test"), 40_000, Map.of(), Map.of(), 0,
            new RiskCaps(60, 30, 30, 70), new RiskAmounts(24_000, 12_000, 12_000, 28_000));

    @Test
    void combinesDepositWeightsAndTestsEachDepositTypeWithTheFullEnteredBudget() {
        var weights = Map.of("CASH", 20, "SAVINGS", 30, "BOND_FUND", 15, "EQUITY_FUND", 15, "INSURANCE", 20);
        var candidates = additionalAllocations(policy, weights, Map.of(SAVINGS, 100_000L), 47_391L);

        assertThat(candidates).extracting(AllocationResult::allocatedByAssetKrw)
                .containsExactly(Map.of(CASH, 47_391L), Map.of(SAVINGS, 47_391L));
    }

    @Test
    void ignoresInsuranceAndUsesTheFullBudgetOnlyForFundTypesWithinWholePlanCaps() {
        var weights = Map.of("SAVINGS", 10, "BOND_FUND", 20, "EQUITY_FUND", 15, "INSURANCE", 55);
        var current = Map.of(SAVINGS, 60_000L, EQUITY_FUND, 40_000L);

        assertThat(additionalAllocations(policy, weights, current, 40_000L))
                .extracting(AllocationResult::allocatedByAssetKrw)
                .containsExactly(Map.of(BOND_FUND, 40_000L));
    }

    @Test
    void depositRecommendationStillWorksWhenTheExistingPlanAlreadyExceedsTheFundCap() {
        var current = Map.of(EQUITY_FUND, 100_000L);

        assertThat(additionalAllocations(policy, Map.of("SAVINGS", 60, "EQUITY_FUND", 40), current, 40_000L))
                .extracting(AllocationResult::allocatedByAssetKrw)
                .containsExactly(Map.of(CASH, 40_000L), Map.of(SAVINGS, 40_000L));
    }

    @Test
    void returnsNoAllocationWhenTheWinningFundGroupCannotTakeTheFullBudget() {
        var weights = Map.of("SAVINGS", 20, "BOND_FUND", 30);
        var current = Map.of(SAVINGS, 40_000L, BOND_FUND, 60_000L);

        assertThat(additionalAllocations(policy, weights, current, 40_000L)).isEmpty();
    }

    @Test
    void usesDepositsForTiesAndRejectsAnInsuranceOnlySnapshot() {
        var tie = Map.of("SAVINGS", 30, "EQUITY_FUND", 30, "INSURANCE", 40);
        Map<AssetClass, Long> current = Map.of(SAVINGS, 100_000L);

        assertThat(additionalAllocations(policy, tie, current, 40_000L))
                .extracting(AllocationResult::allocatedByAssetKrw)
                .containsExactly(Map.of(CASH, 40_000L), Map.of(SAVINGS, 40_000L));
        assertThatThrownBy(() -> additionalAllocations(policy, Map.of("INSURANCE", 100), current, 40_000L))
                .isInstanceOf(ResponseStatusException.class);
    }
}
