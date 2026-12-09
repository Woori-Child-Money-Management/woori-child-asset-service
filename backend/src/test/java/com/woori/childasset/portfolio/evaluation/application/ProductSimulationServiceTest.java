package com.woori.childasset.portfolio.evaluation.application;

import static com.woori.childasset.portfolio.allocation.application.AssetClass.BOND_FUND;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.CASH;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.EQUITY_FUND;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.INSURANCE;
import static com.woori.childasset.portfolio.allocation.application.AssetClass.SAVINGS;
import static org.assertj.core.api.Assertions.assertThat;

import com.woori.childasset.portfolio.allocation.application.AssetClass;
import com.woori.childasset.portfolio.evaluation.application.ProductForecastCalculator.Forecast;
import com.woori.childasset.portfolio.evaluation.application.ProductForecastCalculator.Input;
import com.woori.childasset.portfolio.evaluation.application.ProductForecastCalculator.Unavailable;
import com.woori.childasset.portfolio.product.application.DemoProductPolicies;
import com.woori.childasset.portfolio.product.application.EffectiveProductConditions;
import com.woori.childasset.portfolio.product.application.EffectiveProductConditions.Condition;
import com.woori.childasset.portfolio.product.application.EffectiveProductConditions.FundReturns;
import com.woori.childasset.portfolio.product.application.EffectiveProductConditions.Mode;
import com.woori.childasset.portfolio.product.application.EffectiveProductConditions.State;
import com.woori.childasset.portfolio.product.application.ProductConditionResolver;
import com.woori.childasset.portfolio.product.application.ProductSnapshot;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class ProductSimulationServiceTest {
    private static final LocalDate START = LocalDate.of(2026, 12, 2);
    private final ProductSimulationService calculator = new ProductSimulationService();

    @Test
    void calculatesMarginalCashTiersAndFixedSavingsWithoutAdditionalTax() {
        var cashTerms = conditions(Map.of("settlement_days", 0, "balance_rate_tiers", List.of(
                Map.of("upToKrw", 100_000, "annualRate", new BigDecimal("0.06")),
                Map.of("annualRate", new BigDecimal("0.12")))));
        var cash = forecast(input(CASH, 2, START.plusMonths(2), cashTerms));
        assertThat(cash.principalKrw()).isEqualTo(200_000L);
        assertAmounts(cash, 202_000L, 202_000L, 202_000L);

        var savingsTerms = conditions(Map.of("settlement_days", 0, "base_annual_rate", new BigDecimal("0.03"),
                "tax_rule", Map.of("rate", new BigDecimal("0.154"))));
        var savings = forecast(input(SAVINGS, 12, START.plusYears(1), savingsTerms));
        assertThat(savings.principalKrw()).isEqualTo(1_200_000L);
        assertAmounts(savings, 1_219_500L, 1_219_500L, 1_219_500L);
    }

    @Test
    void calculatesZeroInterestAndRejectsSavingsPaidAfterTheTarget() {
        var terms = conditions(Map.of("settlement_days", 2, "base_annual_rate", BigDecimal.ZERO));
        assertThat(calculator.calculate(input(SAVINGS, 12, START.plusYears(1), terms)))
                .isEqualTo(new Unavailable("PAYOUT_AFTER_TARGET"));
        var forecast = forecast(input(SAVINGS, 12, START.plusYears(1).plusDays(4), terms));
        assertAmounts(forecast, 1_200_000L, 1_200_000L, 1_200_000L);
        assertThat(forecast.availableOn()).isEqualTo(LocalDate.of(2027, 12, 6));
    }

    @Test
    void usesTheExistingDemoFundScenariosWithoutDeductingTheIncludedAnnualFee() {
        var bond = forecast(input(BOND_FUND, 12, START.plusYears(1), demoFund(BOND_FUND)));
        assertAmounts(bond, 1_186_960L, 1_219_412L, 1_232_258L);
        var equity = forecast(input(EQUITY_FUND, 12, START.plusYears(1), demoFund(EQUITY_FUND)));
        assertAmounts(equity, 1_100_080L, 1_238_653L, 1_295_419L);
        assertThat(equity.calculationVersion()).isEqualTo("F06_V1/DEMO_FUND_RETURNS_V1");
    }

    @Test
    void appliesExplicitFrontAndExitFeesAndIncludesRedemptionSettlement() {
        var terms = conditions(Map.of("settlement_days", 2, "front_end_fee", new BigDecimal("0.10"),
                "back_end_fee", new BigDecimal("0.05"), "total_expense_ratio", BigDecimal.ZERO));
        var rates = new FundReturns(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, START,
                "TEST", "fund-test", "ACTUAL", "ANNUAL_EFFECTIVE", false, false);
        var effective = new EffectiveProductConditions(terms.fields(), rates, Map.of());
        var forecast = forecast(input(BOND_FUND, 1, START.plusMonths(1), effective));

        assertAmounts(forecast, 85_500L, 85_500L, 85_500L);
        assertThat(forecast.comparableCostKrw()).isEqualTo(14_500L);
        assertThat(forecast.availableOn()).isEqualTo(LocalDate.of(2027, 1, 1));
    }

    @Test
    void reportsMissingFundAssumptionsAndInsuranceQuote() {
        var terms = conditions(Map.of("settlement_days", 0));
        assertThat(calculator.calculate(input(BOND_FUND, 12, START.plusYears(1), terms)))
                .isEqualTo(new Unavailable("FUND_RETURNS_UNAVAILABLE"));
        assertThat(calculator.calculate(input(INSURANCE, 120, START.plusYears(10), terms)))
                .isEqualTo(new Unavailable("INSURANCE_QUOTE_MISMATCH"));
    }

    private static void assertAmounts(Forecast forecast, long pessimistic, long base, long optimistic) {
        assertThat(forecast.pessimisticNetKrw()).isEqualTo(pessimistic);
        assertThat(forecast.baseNetKrw()).isEqualTo(base);
        assertThat(forecast.optimisticNetKrw()).isEqualTo(optimistic);
    }

    private Forecast forecast(Input input) {
        var outcome = calculator.calculate(input);
        assertThat(outcome).isInstanceOf(Forecast.class);
        return (Forecast) outcome;
    }

    private static Input input(AssetClass asset, int months, LocalDate target, EffectiveProductConditions conditions) {
        return new Input(UUID.randomUUID(), asset, 100_000L, START, target, months, conditions, null);
    }

    private static EffectiveProductConditions conditions(Map<String, ?> values) {
        return new EffectiveProductConditions(values.entrySet().stream().collect(Collectors.toMap(
                Map.Entry::getKey, entry -> new Condition(State.KNOWN, entry.getValue()))), null, Map.of());
    }

    private static EffectiveProductConditions demoFund(AssetClass asset) {
        var option = new ProductSnapshot.Option(UUID.randomUUID(), "DEMO", "ACTIVE", "FLEXIBLE", null,
                null, 10_000L, null, null, null, Map.of(), Map.of(), Map.of("status", "UNKNOWN"));
        var product = new ProductSnapshot(UUID.randomUUID(), "F06-DEMO", "DEMO", "DEMO", "FUND", asset.name(),
                "ACTIVE", true, false, START, null, "demo", null, Map.of(), Map.of("settlementDays", 0L,
                "frontEndFee", BigDecimal.ZERO, "backEndFee", BigDecimal.ZERO,
                "totalExpenseRatio", new BigDecimal("0.50")), List.of(option), List.of());
        return new ProductConditionResolver(new DemoProductPolicies()).resolve(product, option, Mode.DEMO, START);
    }
}
