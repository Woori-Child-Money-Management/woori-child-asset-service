package com.woori.childasset.portfolio.allocation.application;

import com.woori.childasset.portfolio.context.application.ProfileInput.InvestmentType;
import com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceType;
import com.woori.childasset.portfolio.context.persistence.RecommendationPolicyRepository.VersionConfig;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.woori.childasset.portfolio.allocation.application.AllocationException.Code.INVALID_INPUT;
import static com.woori.childasset.portfolio.allocation.application.AllocationException.Code.INVALID_POLICY;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.BOND_FUND;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.CASH;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.EQUITY_FUND;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.INSURANCE;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.SAVINGS;
import static com.woori.childasset.portfolio.context.application.ProfileInput.InvestmentType.AGGRESSIVE;
import static com.woori.childasset.portfolio.context.application.ProfileInput.InvestmentType.BALANCED_RISK;
import static com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceType.BALANCED;
import static com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceType.RETURN_FIRST;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AssetAllocationEngineTest {

    private static final UUID POLICY_ID = UUID.fromString("30000000-0000-4000-8000-000000000003");
    private static final String HASH = "a".repeat(64);

    private final AllocationPolicyReader reader = new AllocationPolicyReader(JsonMapper.builder().build());
    private final AssetAllocationEngine engine = new AssetAllocationEngine();

    @Test
    void usesAllTwentyFiveApprovedVectorsWithoutRepeatingPreferenceAdjustment() throws IOException {
        String[][] expected = {
                {"20/80/0/0/0", "20/80/0/0/0", "20/80/0/0/0", "35/65/0/0/0", "20/80/0/0/0"},
                {"20/75/5/0/0", "20/65/15/0/0", "20/60/15/0/5", "35/50/15/0/0", "20/60/15/0/5"},
                {"20/55/20/5/0", "20/45/20/15/0", "20/35/20/15/10", "35/30/20/15/0", "20/35/20/15/10"},
                {"15/40/25/20/0", "15/30/25/30/0", "15/20/25/30/10", "30/15/25/30/0", "15/20/25/30/10"},
                {"10/30/20/40/0", "10/20/20/50/0", "10/5/20/60/5", "25/5/20/50/0", "10/15/20/50/5"}
        };
        var policy = policy();
        for (InvestmentType type : InvestmentType.values()) {
            for (PreferenceType preference : PreferenceType.values()) {
                var result = engine.allocate(policy, type, preference, 120, 100_000);
                var vector = Arrays.stream(expected[type.ordinal()][preference.ordinal()].split("/"))
                        .map(Integer::parseInt).toList();
                assertThat(result.targetWeightsPercent().values()).containsExactlyElementsOf(vector);
                assertThat(result.allocatedByAssetKrw().values()).allMatch(amount -> amount > 0);
                assertThat(result.allocatedByAssetKrw().values().stream().mapToLong(Long::longValue).sum()
                        + result.unallocatedKrw()).isEqualTo(100_000);
            }
        }
    }

    @Test
    void appliesPeriodCapsAtBothSidesOfEachBoundary() throws IOException {
        var policy = policy();
        assertThat(amounts(policy, 36)).containsOnlyKeys(CASH, SAVINGS);
        assertThat(amounts(policy, 37)).containsEntry(BOND_FUND, 200_000L).doesNotContainKey(EQUITY_FUND);
        assertThat(amounts(policy, 59)).isEqualTo(amounts(policy, 37));
        assertThat(amounts(policy, 60)).containsEntry(BOND_FUND, 200_000L).containsEntry(EQUITY_FUND, 300_000L);
        assertThat(amounts(policy, 119)).isEqualTo(amounts(policy, 60)).doesNotContainKey(INSURANCE);
        assertThat(amounts(policy, 120)).containsEntry(INSURANCE, 50_000L)
                .containsEntry(EQUITY_FUND, 600_000L).containsEntry(BOND_FUND, 200_000L);
    }

    @Test
    void cutsCombinedExcessInEquityBondThenInsuranceOrder() {
        var policy = synthetic(Map.of(CASH, 10, SAVINGS, 45, BOND_FUND, 15, EQUITY_FUND, 20, INSURANCE, 10),
                new AllocationResult.RiskCaps(100, 100, 100, 5));
        var result = engine.allocate(policy, AGGRESSIVE, RETURN_FIRST, 120, 100);

        assertThat(result.allocatedByAssetKrw()).containsExactlyInAnyOrderEntriesOf(
                Map.of(CASH, 10L, SAVINGS, 85L, INSURANCE, 5L));
    }

    @Test
    void keepsRemainderInSafeAllocationOrLeavesItUnallocatedWhenNeitherIsAvailable() throws IOException {
        var normal = engine.allocate(policy(), BALANCED_RISK, BALANCED, 120, 1);
        assertThat(normal.allocatedByAssetKrw()).containsExactlyEntriesOf(Map.of(SAVINGS, 1L));

        var noSavings = synthetic(Map.of(CASH, 50, SAVINGS, 0, BOND_FUND, 50, EQUITY_FUND, 0, INSURANCE, 0),
                new AllocationResult.RiskCaps(100, 100, 100, 100));
        assertThat(engine.allocate(noSavings, AGGRESSIVE, RETURN_FIRST, 120, 3).allocatedByAssetKrw())
                .containsEntry(CASH, 2L).containsEntry(BOND_FUND, 1L);

        var noSafeAsset = synthetic(Map.of(CASH, 0, SAVINGS, 0, BOND_FUND, 50, EQUITY_FUND, 50, INSURANCE, 0),
                new AllocationResult.RiskCaps(100, 100, 100, 100));
        var noSafe = engine.allocate(noSafeAsset, AGGRESSIVE, RETURN_FIRST, 120, 3);
        assertThat(noSafe.unallocatedKrw()).isEqualTo(1);
        assertThat(noSafe.allocatedByAssetKrw()).containsOnlyKeys(BOND_FUND, EQUITY_FUND);
    }

    @Test
    void isDeterministicAndDoesNotOverflowForLargeWonBudgets() throws IOException {
        var policy = policy();
        var result = engine.allocate(policy, AGGRESSIVE, RETURN_FIRST, 120, Long.MAX_VALUE);

        assertThat(result).isEqualTo(engine.allocate(policy, AGGRESSIVE, RETURN_FIRST, 120, Long.MAX_VALUE));
        assertThat(result.allocatedByAssetKrw().values().stream().mapToLong(Long::longValue).sum()
                + result.unallocatedKrw()).isEqualTo(Long.MAX_VALUE);
        assertThat(result.riskCapAmountsKrw().combinedKrw()).isPositive();

        assertThatThrownBy(() -> engine.allocate(policy, AGGRESSIVE, RETURN_FIRST, 0, 100_000))
                .isInstanceOfSatisfying(AllocationException.class, e -> assertThat(e.code()).isEqualTo(INVALID_INPUT));
        assertThatThrownBy(() -> engine.allocate(policy, AGGRESSIVE, RETURN_FIRST, 120, 0))
                .isInstanceOfSatisfying(AllocationException.class, e -> assertThat(e.code()).isEqualTo(INVALID_INPUT));
    }

    @Test
    void rejectsInvalidWeightsAndNonIncreasingPeriodCaps() throws IOException {
        var input = fixture();
        for (String invalid : List.of(input.replace("\"CASH\":20", "\"CASH\":21"),
                input.replace("\"CASH\":20", "\"CASH\":20.5"),
                input.replace("\"throughMonths\":59", "\"throughMonths\":36"),
                "{}")) {
            assertThatThrownBy(() -> reader.read(POLICY_ID, new VersionConfig("v5.2", invalid, HASH)))
                    .isInstanceOfSatisfying(AllocationException.class, e -> assertThat(e.code()).isEqualTo(INVALID_POLICY));
        }
    }

    private Map<AssetClass, Long> amounts(AllocationPolicy policy, int months) {
        return engine.allocate(policy, AGGRESSIVE, RETURN_FIRST, months, 1_000_000).allocatedByAssetKrw();
    }

    private AllocationPolicy policy() throws IOException {
        return reader.read(POLICY_ID, new VersionConfig("v5.2", fixture(), HASH));
    }

    private String fixture() throws IOException {
        try (var resource = getClass().getResourceAsStream("/policy/f03-v5.2-test.json")) {
            return new String(resource.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private AllocationPolicy synthetic(Map<AssetClass, Integer> weights, AllocationResult.RiskCaps caps) {
        return new AllocationPolicy(new AllocationResult.PolicyVersion(POLICY_ID, "test", HASH),
                Map.of(AGGRESSIVE, Map.of(RETURN_FIRST, weights)), Map.of(AGGRESSIVE, caps), List.of());
    }
}
