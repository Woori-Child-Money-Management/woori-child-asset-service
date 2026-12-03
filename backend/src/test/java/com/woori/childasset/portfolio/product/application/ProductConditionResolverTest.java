package com.woori.childasset.portfolio.product.application;

import static com.woori.childasset.portfolio.product.application.EffectiveProductConditions.Mode.DEMO;
import static com.woori.childasset.portfolio.product.application.EffectiveProductConditions.Mode.STRICT;
import static com.woori.childasset.portfolio.product.application.EffectiveProductConditions.State.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ProductConditionResolverTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);
    private final ProductConditionResolver resolver = new ProductConditionResolver(new DemoProductPolicies());

    @Test
    void interpretsOnlyExplicitUnknownsAndPreservesSourceValuesAndStates() {
        var option = new ProductSnapshot.Option(UUID.randomUUID(), "fund", "ACTIVE", "MONTHLY", null, null,
                20_000L, null, null, null, Map.of(), Map.of(
                        "min_monthly_krw", Map.of("status", "KNOWN"),
                        "min_initial_amount", Map.of("status", "UNKNOWN"),
                        "term_months", Map.of("status", "N/A"),
                        "max_monthly_krw", Map.of("status", "UNLIMITED")), Map.of());
        var product = fund(option);
        var demo = resolver.resolve(product, option, DEMO, TODAY);
        var strict = resolver.resolve(product, option, STRICT, TODAY);

        assertThat(demo.value("min_monthly_krw")).isEqualTo(20_000L);
        assertThat(demo.field("min_initial_amount").state()).isEqualTo(DEMO_ASSUMPTION);
        assertThat(demo.value("min_initial_amount")).isEqualTo(10_000);
        assertThat(strict.field("min_initial_amount").state()).isEqualTo(UNKNOWN);
        assertThat(demo.field("term_months").state()).isEqualTo(NOT_APPLICABLE);
        assertThat(demo.field("max_monthly_krw").state()).isEqualTo(UNLIMITED);
        assertThat(demo.field("max_total_krw").state()).isEqualTo(UNKNOWN);
        assertThat(demo.value("sale_available")).isNull();
        assertThat(demo.assumptions().keySet()).containsExactlyInAnyOrder("min_initial_amount", "return_scenario_rules");
        assertThat(strict.assumptions()).isEmpty();
    }

    @Test
    void suppliesFundScenariosAndSharedCostBasisOnlyWhenEffective() {
        var option = new ProductSnapshot.Option(UUID.randomUUID(), "fund", "ACTIVE", "FLEXIBLE", null, null,
                null, null, null, null, Map.of(), Map.of(), Map.of());
        var product = fund(option);
        var conditions = resolver.resolve(product, option, DEMO, TODAY);

        assertThat(conditions.fundReturns().pessimistic()).isEqualByComparingTo("-0.02");
        assertThat(conditions.fundReturns().base()).isEqualByComparingTo("0.03");
        assertThat(conditions.fundReturns().optimistic()).isEqualByComparingTo("0.05");
        assertThat(conditions.fundReturns().feeIncluded()).isTrue();
        assertThat(conditions.fundReturns().taxIncluded()).isFalse();
        assertThat(conditions.fundReturns().policyVersion()).isEqualTo("DEMO_FUND_RETURNS_V1");
        assertThat(resolver.resolve(product, option, DEMO, TODAY.minusDays(1)).fundReturns()).isNull();
        assertThat(resolver.resolve(product, option, STRICT, TODAY).fundReturns()).isNull();
    }

    @Test
    void onlyDesignatedProductsCanUseSaleAssumptionsAndOnlyApprovedOptionsCanUseFixtures() {
        var optionId = UUID.randomUUID();
        var policies = new DemoProductPolicies(Map.of(
                DemoProductPolicies.ELIGIBILITY, Map.of("productCodes", List.of("INSURANCE-A"),
                        "demoSaleAvailable", true, "minimumAge", 19, "relationship", "SELF"),
                DemoProductPolicies.INSURANCE, Map.of("approvedQuoteOptions", Map.of(
                        optionId.toString(), "DEMO_TEST_V1"))));
        var configured = new ProductConditionResolver(policies);
        var option = new ProductSnapshot.Option(optionId, "fund", "INACTIVE", null, null, null,
                null, null, null, null, Map.of(), Map.of(), Map.of());
        var product = new ProductSnapshot(UUID.randomUUID(), "INSURANCE-A", "demo", "demo", "SAVINGS_INSURANCE",
                "INSURANCE", "ACTIVE", null, false, TODAY, null, "catalog-v1", null, Map.of(), Map.of(),
                List.of(option), List.of());
        var approved = fixture(optionId);
        var other = fixture(UUID.randomUUID());

        assertThat(configured.resolve(product, option, DEMO, TODAY).value("sale_available")).isEqualTo(true);
        assertThat(configured.resolve(product, option, STRICT, TODAY).value("sale_available")).isNull();
        assertThat(configured.permitsFixture(product, approved)).isTrue();
        assertThat(configured.permitsFixture(product, other)).isFalse();
        assertThat(resolver.permitsFixture(product, approved)).isFalse();
    }

    @Test
    void appliesNewDefaultsOnlyToApprovedDemoOptionPairs() {
        var withdrawal = Map.of("status", "KNOWN", "raw", "published early-termination rule");
        UUID approvedId = UUID.fromString("f2bfce18-96a1-5ef5-bf30-d3e6d58172fc");
        var approved = savings("P010000110", "S02-12", approvedId, withdrawal);
        var otherOption = savings("P010000110", "S02-24", UUID.randomUUID(), withdrawal);
        var otherProduct = savings("OTHER", "S02-12", approvedId, withdrawal);
        var otherId = savings("P010000110", "S02-12", UUID.randomUUID(), withdrawal);

        var demo = resolver.resolve(approved, approved.options().getFirst(), DEMO, TODAY);
        assertThat(demo.field("payment_cycle")).isEqualTo(new EffectiveProductConditions.Condition(DEMO_ASSUMPTION, "MONTHLY"));
        assertThat(demo.value("min_monthly_krw")).isEqualTo(10_000);
        assertThat(demo.value("settlement_days")).isEqualTo(0);
        assertThat(demo.value("early_termination_rate_rule")).isEqualTo(Map.of("penalty", true));
        assertThat(demo.value("max_monthly_krw")).isEqualTo(500_000L);

        var strict = resolver.resolve(approved, approved.options().getFirst(), STRICT, TODAY);
        assertThat(strict.value("payment_cycle")).isEqualTo("수시");
        assertThat(strict.value("early_termination_rate_rule")).isEqualTo(withdrawal);
        assertThat(strict.field("settlement_days").state()).isEqualTo(UNKNOWN);
        assertThat(strict.assumptions()).isEmpty();
        for (var product : List.of(otherOption, otherProduct, otherId)) {
            var resolved = resolver.resolve(product, product.options().getFirst(), DEMO, TODAY);
            assertThat(resolved.value("payment_cycle")).isEqualTo("수시");
            assertThat(resolved.field("settlement_days").state()).isEqualTo(UNKNOWN);
            assertThat(resolved.field("min_monthly_krw").state()).isEqualTo(UNKNOWN);
        }
        assertThat(approved.options().getFirst().rules()).containsEntry("paymentCycle", "수시");
    }

    private ProductSnapshot savings(String productCode, String optionCode, UUID optionId,
                                    Map<String, String> withdrawalRule) {
        var option = new ProductSnapshot.Option(optionId, optionCode, "ACTIVE", "FLEXIBLE", 12L, null,
                null, 500_000L, 6_000_000L, null, Map.of("paymentCycle", "수시"), Map.of(), Map.of());
        return new ProductSnapshot(UUID.randomUUID(), productCode, "demo", "demo", "SAVINGS", "SAVINGS", "ACTIVE",
                null, false, TODAY, null, "catalog-v1", null, Map.of(),
                Map.of("earlyTerminationRateRule", withdrawalRule), List.of(option), List.of());
    }

    private ProductSnapshot.RefundQuote fixture(UUID optionId) {
        return new ProductSnapshot.RefundQuote(UUID.randomUUID(), optionId, "fixture", "DEMO_TEST_V1", TODAY,
                100_000L, 30L, 60L, 120L, TODAY, TODAY.plusMonths(120), Map.of("fixtureOnly", true), List.of(),
                "hash", null, "DEMO", List.of());
    }

    private ProductSnapshot fund(ProductSnapshot.Option option) {
        return new ProductSnapshot(UUID.randomUUID(), "FUND-A", "demo", "demo", "FUND", "BOND_FUND", "ACTIVE",
                null, false, TODAY, null, "catalog-v1", null, Map.of(), Map.of(), List.of(option), List.of());
    }
}
