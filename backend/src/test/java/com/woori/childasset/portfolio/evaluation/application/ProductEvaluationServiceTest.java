package com.woori.childasset.portfolio.evaluation.application;

import static com.woori.childasset.portfolio.allocation.application.AssetClass.*;
import static com.woori.childasset.portfolio.product.application.EffectiveProductConditions.Mode.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.woori.childasset.portfolio.allocation.application.AllocationResult;
import com.woori.childasset.portfolio.allocation.application.AssetClass;
import com.woori.childasset.portfolio.context.application.InvestmentProfile;
import com.woori.childasset.portfolio.context.application.ProfileInput.*;
import com.woori.childasset.portfolio.context.application.RecommendationContext;
import com.woori.childasset.portfolio.context.application.RecommendationContext.*;
import com.woori.childasset.portfolio.product.application.DemoProductPolicies;
import com.woori.childasset.portfolio.product.application.ProductCatalogQuery;
import com.woori.childasset.portfolio.product.application.ProductConditionResolver;
import com.woori.childasset.portfolio.product.application.ProductSnapshot;
import com.woori.childasset.portfolio.product.application.ProductSnapshot.Option;
import com.woori.childasset.portfolio.product.application.ProductSnapshot.RefundQuote;
import com.woori.childasset.portfolio.product.application.ProductSnapshot.RefundValue;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class ProductEvaluationServiceTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);
    private static final UUID POLICY = UUID.randomUUID();
    private static final long BUDGET = 450_000L;
    private static final String CATALOG_VERSION = "catalog-v1";
    private final ProductCatalogQuery catalog = mock(ProductCatalogQuery.class);
    private final ProductEvaluationService service = new ProductEvaluationService(catalog,
            new ProductConditionResolver(new DemoProductPolicies()), new ProductSimulationService());

    @Test
    void preservesOptionRemainderAndNormalizesReturnsWithinTheSameTerm() {
        var capped = savingsOption("capped", 12, 420_000L);
        var full = savingsOption("full", 12, 450_000L);
        var differentTerm = savingsOption("different-term", 24, 450_000L);
        stub(product(SAVINGS, List.of(capped, full, differentTerm), savingsTerms(), List.of()));

        var result = service.evaluate(context(3, 120, 1_000_000L), allocation(Map.of(SAVINGS, BUDGET)), STRICT,
                facts(capped, full, differentTerm), input -> forecast(input,
                        input.optionId().equals(capped.optionId()) ? 0 : 100_000));

        assertThat(result.status()).isEqualTo(ProductEvaluationResult.Status.COMPLETED);
        assertThat(result.unallocatedKrw()).isZero();
        var ranked = result.candidates().stream().filter(candidate -> candidate.group().calculationMonths() == 12).toList();
        assertThat(ranked).extracting(ProductEvaluationResult.Candidate::optionId)
                .containsExactly(full.optionId(), capped.optionId());
        assertThat(ranked.getLast().applicableMonthlyKrw()).isEqualTo(420_000L);
        assertThat(ranked.getLast().remainderKrw()).isEqualTo(30_000L);
        assertThat(ranked.getLast().scores().returnScore()).isEqualByComparingTo("0");
        assertThat(result.candidates()).anySatisfy(candidate -> {
            assertThat(candidate.optionId()).isEqualTo(differentTerm.optionId());
            assertThat(candidate.scores().returnScore()).isEqualByComparingTo("50");
        });
    }

    @Test
    void comparesAvailableSavingsTermsWhenTheDraftHasNoSavingsPreference() {
        var shortTerm = savingsOption("short", 12, BUDGET);
        var longerTerm = savingsOption("longer", 24, BUDGET);
        stub(product(SAVINGS, List.of(shortTerm, longerTerm), savingsTerms(), List.of()));
        var context = context(3, 120, 1_000_000L);
        var allocation = allocation(Map.of(SAVINGS, BUDGET));
        var verified = facts(shortTerm, longerTerm);

        var allTerms = service.evaluateForRecommendation(context, allocation, STRICT, verified, null, true);
        assertThat(allTerms.candidates()).extracting(ProductEvaluationResult.Candidate::optionId)
                .containsExactlyInAnyOrder(shortTerm.optionId(), longerTerm.optionId());

        var chosenTerm = new ProductEvaluationService.SavingsPreference(ProductEvaluationService.SavingsMode.FLEXIBLE, 12);
        var filtered = service.evaluateForRecommendation(context, allocation, STRICT, verified, chosenTerm, true);
        assertThat(filtered.candidates()).extracting(ProductEvaluationResult.Candidate::optionId)
                .containsExactly(shortTerm.optionId());
    }

    @Test
    void fallsBackToSavingsAfterInsuranceRejectionAndConservesBudget() {
        var capped = savingsOption("capped", 12, 420_000L);
        var insurance = insuranceOption("ACTIVE");
        stub(product(SAVINGS, List.of(capped), savingsTerms(), List.of()),
                product(INSURANCE, List.of(insurance), insuranceTerms(), List.of(quote(insurance, "ACTUAL"))));

        var result = service.evaluate(context(2, 120, 1_000_000L),
                allocation(Map.of(SAVINGS, 350_000L, INSURANCE, 100_000L)), STRICT, facts(capped, insurance),
                input -> forecast(input, 100_000));

        assertThat(result.status()).isEqualTo(ProductEvaluationResult.Status.PARTIAL);
        assertThat(result.exclusions()).anySatisfy(exclusion -> assertThat(exclusion.reason()).isEqualTo("INS_CASHFLOW"));
        assertThat(result.allocations().get(SAVINGS).evaluationKrw()).isEqualTo(420_000L);
        assertThat(result.unallocatedKrw()).isEqualTo(30_000L);
        assertThat(result.allocations().values().stream().mapToLong(ProductEvaluationResult.AssetAllocation::evaluationKrw)
                .sum() + result.unallocatedKrw()).isEqualTo(BUDGET);
    }

    @Test
    void insuranceUsesMatchedCashFlowsWithoutRequiringOptInOrAcknowledgement() {
        var option = insuranceOption("ACTIVE");
        var quote = quote(option, "ACTUAL");
        stub(product(INSURANCE, List.of(option), insuranceTerms(), List.of(quote)));
        var calculator = mock(ProductForecastCalculator.class);
        when(calculator.calculate(any())).thenAnswer(call -> {
            ProductForecastCalculator.Input input = call.getArgument(0);
            assertThat(input.refundQuote()).isSameAs(quote);
            assertThat(input.monthlyKrw()).isEqualTo(100_000L);
            return new ProductForecastCalculator.Forecast(6_000_000, 6_800_000, 7_200_000, 7_600_000,
                    new BigDecimal("0.02"), input.targetDate(), 0L, "test-calculator");
        });

        var result = service.evaluate(context(3, 120, 100_000L),
                allocation(Map.of(SAVINGS, 350_000L, INSURANCE, 100_000L)), STRICT, facts(option), calculator);

        assertThat(result.candidates()).singleElement().satisfies(candidate -> {
            assertThat(candidate.budgetCheck()).isEqualTo(ProductEvaluationResult.BudgetCheck.RECHECK_ACTUAL_COMBINATION);
            assertThat(candidate.scores().stability()).isEqualByComparingTo("91");
            assertThat(candidate.scores().flexibility()).isEqualByComparingTo("0");
            assertThat(candidate.scores().returnScore()).isEqualByComparingTo("50");
            assertThat(candidate.scores().liquidity()).isEqualByComparingTo("60");
        });
        var simulated = service.evaluate(context(3, 120, 100_000L),
                allocation(Map.of(SAVINGS, 350_000L, INSURANCE, 100_000L)), STRICT, facts(option));
        assertThat(simulated.candidates()).singleElement().satisfies(candidate -> {
            var forecast = candidate.forecast();
            assertThat(forecast.principalKrw()).isEqualTo(6_000_000L);
            assertThat(forecast.pessimisticNetKrw()).isEqualTo(6_800_000L);
            assertThat(forecast.baseNetKrw()).isEqualTo(7_200_000L);
            assertThat(forecast.optimisticNetKrw()).isEqualTo(7_600_000L);
            assertThat(forecast.guaranteedAnnualIrr()).isBetween(new BigDecimal("0.016"), new BigDecimal("0.018"));
            assertThat(forecast.availableOn()).isEqualTo(TODAY.plusYears(10));
        });
    }

    @Test
    void rejectsUnapprovedDemoQuoteAndMismatchedContractBeforeCallingCalculator() {
        var option = insuranceOption("ACTIVE");
        var actual = quote(option, "ACTUAL");
        var demo = quote(option, "DEMO");
        var calculator = mock(ProductForecastCalculator.class);
        var allocation = allocation(Map.of(SAVINGS, 350_000L, INSURANCE, 100_000L));

        stub(product(INSURANCE, List.of(option), insuranceTerms(), List.of(demo)));
        var unapproved = service.evaluate(context(3, 120, 450_000L), allocation, DEMO, facts(option), calculator);
        assertThat(unapproved.exclusions()).extracting(ProductEvaluationResult.Exclusion::reason).containsExactly("INS_REFUND");

        stub(product(INSURANCE, List.of(option), insuranceTerms(), List.of(actual)));
        var tooShort = service.evaluate(context(3, 119, 450_000L), allocation, STRICT, facts(option), calculator);
        assertThat(tooShort.exclusions()).extracting(ProductEvaluationResult.Exclusion::reason).containsExactly("INS_TERM");

        var insufficient = service.evaluate(context(3, 120, 99_999L), allocation, STRICT, facts(option), calculator);
        assertThat(insufficient.exclusions()).extracting(ProductEvaluationResult.Exclusion::reason).containsExactly("INS_CASHFLOW");
        verifyNoInteractions(calculator);
    }

    @Test
    void reusesResolvedFundConditionsForForecastAndRankingAndKeepsEqualReturnsAtFifty() {
        var first = fundOption("first");
        var second = fundOption("second");
        var product = new ProductSnapshot(UUID.randomUUID(), "fund", "demo", "demo", "FUND", "BOND_FUND",
                "ACTIVE", true, true, TODAY, null, CATALOG_VERSION, null, Map.of(),
                Map.of("riskGrade", 6L, "installmentAvailable", true, "partialRedemptionAllowed", true,
                        "settlementDays", 1L, "redemptionFeeRule", Map.of("penalty", false)),
                List.of(first, second), List.of());
        stub(product);
        var seen = new java.util.HashMap<UUID, ProductForecastCalculator.Input>();

        var result = service.evaluate(context(3, 120, 1_000_000L), allocation(Map.of(BOND_FUND, BUDGET)),
                DEMO, facts(first, second), input -> {
                    seen.put(input.optionId(), input);
                    assertThat(input.conditions().fundReturns().feeIncluded()).isTrue();
                    long principal = input.monthlyKrw() * input.calculationMonths();
                    long cost = input.optionId().equals(second.optionId()) ? 1L : 2L;
                    return new ProductForecastCalculator.Forecast(principal, principal - 100, principal + 100,
                            principal + 200, null, input.targetDate(), cost, "test-calculator");
                });

        assertThat(result.candidates()).extracting(ProductEvaluationResult.Candidate::optionId)
                .containsExactly(second.optionId(), first.optionId());
        assertThat(result.candidates()).allSatisfy(candidate -> {
            assertThat(candidate.conditions()).isSameAs(seen.get(candidate.optionId()).conditions());
            assertThat(candidate.scores().returnScore()).isEqualByComparingTo("50");
        });
    }

    private Option fundOption(String code) {
        return new Option(UUID.randomUUID(), code, "ACTIVE", "FLEXIBLE", null, null, 10_000L, null, null,
                null, Map.of("paymentCycle", "MONTHLY", "paymentChangeable", true,
                        "paymentSuspendable", true, "additionalPaymentAllowed", true),
                Map.of("term_months", Map.of("status", "N/A"), "max_monthly_krw", Map.of("status", "UNLIMITED"),
                        "max_total_krw", Map.of("status", "UNLIMITED")), Map.of());
    }

    private void stub(ProductSnapshot... products) {
        when(catalog.findActualRecommendationPage(0, 100)).thenReturn(List.of(products));
        for (var product : products) {
            when(catalog.findForDemoReview(product.productId())).thenReturn(java.util.Optional.of(product));
        }
    }

    private RecommendationContext context(int score, int months, long available) {
        UUID family = UUID.randomUUID();
        return new RecommendationContext(UUID.randomUUID(), family, UUID.randomUUID(),
                new Target(family, UUID.randomUUID(), null, TODAY.plusMonths(months), months, 10_000_000L, BUDGET),
                TODAY, new InvestmentProfile(UUID.randomUUID(), 1, InvestmentType.BALANCED_RISK,
                        PreferenceType.BALANCED, score, PreferenceAssessment.FINAL, Instant.EPOCH),
                POLICY, "v5.2", new CatalogReference(CATALOG_VERSION, TODAY),
                new HouseholdBudget(available, YearMonth.from(TODAY), BudgetBasis.BEFORE_SERVICE_PAYMENTS,
                        "be2-test", 0L, 0L), BudgetComparison.WITHIN_AVAILABLE, null, List.of(),
                new ApplicantFacts(TODAY.minusYears(30), List.of()));
    }

    private AllocationResult allocation(Map<AssetClass, Long> amounts) {
        return new AllocationResult(new AllocationResult.PolicyVersion(POLICY, "v5.2", "test-hash"), BUDGET,
                Map.of(), amounts, 0L, new AllocationResult.RiskCaps(100, 100, 100, 100),
                new AllocationResult.RiskAmounts(BUDGET, BUDGET, BUDGET, BUDGET));
    }

    private ProductSnapshot product(AssetClass asset, List<Option> options, Map<String, Object> terms,
                                    List<RefundQuote> quotes) {
        return new ProductSnapshot(UUID.randomUUID(), asset.name(), "demo", "demo",
                asset == INSURANCE ? "SAVINGS_INSURANCE" : asset.name(), asset.name(), "ACTIVE", true, true,
                TODAY, null, CATALOG_VERSION, null, Map.of(), terms, options, quotes);
    }

    private Option savingsOption(String code, long months, long cap) {
        return new Option(UUID.randomUUID(), code, "ACTIVE", "FLEXIBLE", months, null, 10_000L, cap,
                cap * months, new BigDecimal("0.02"), Map.of("paymentCycle", "MONTHLY", "paymentChangeable", false,
                        "paymentSuspendable", false, "additionalPaymentAllowed", false), Map.of(), Map.of());
    }

    private Option insuranceOption(String status) {
        return option("insurance", status, "MONTHLY", 120, 60L, 100_000L, 100_000L, 6_000_000L);
    }

    private Option option(String code, String status, String payment, long months, Long paymentMonths,
                          long minimum, long cap, long total) {
        return new Option(UUID.randomUUID(), code, status, payment, months, paymentMonths, minimum, cap, total,
                null, Map.of("paymentCycle", "MONTHLY", "paymentChangeable", false,
                        "paymentSuspendable", false, "additionalPaymentAllowed", false), Map.of(), Map.of());
    }

    private Map<String, Object> savingsTerms() {
        return Map.of("depositProtected", true, "principalGuaranteed", true, "partialWithdrawalAllowed", false,
                "earlyTerminationAllowed", true, "settlementDays", 0L, "earlyTerminationRateRule", Map.of("penalty", true));
    }

    private Map<String, Object> insuranceTerms() {
        return Map.of("depositProtected", true, "partialWithdrawalAllowed", false, "earlyTerminationAllowed", true,
                "settlementDays", 0L, "withdrawalPenalty", Map.of("penalty", true), "currencyCode", "KRW", "isVariable", false);
    }

    private ProductEvaluationService.VerifiedFacts facts(Option... options) {
        return new ProductEvaluationService.VerifiedFacts(
                java.util.Arrays.stream(options).map(Option::optionId).collect(java.util.stream.Collectors.toSet()),
                Set.of("test-condition-hash"), ProductEvaluationResult.FutureCashflow.UNAVAILABLE);
    }

    private ProductForecastCalculator.Forecast forecast(ProductForecastCalculator.Input input, long gain) {
        long principal = input.monthlyKrw() * input.calculationMonths();
        return new ProductForecastCalculator.Forecast(principal, principal, principal + gain, principal + gain,
                null, input.targetDate(), 0L, "test-calculator");
    }

    private RefundQuote quote(Option option, String mode) {
        var schedule = IntStream.rangeClosed(1, 60).mapToObj(month ->
                Map.of("amountKrw", 100_000L, "dueDate", TODAY.plusMonths(month).toString())).toList();
        var values = List.of(value(12, "SURRENDER", "PESSIMISTIC", 840_000),
                value(36, "SURRENDER", "PESSIMISTIC", 3_240_000), value(60, "SURRENDER", "PESSIMISTIC", 6_000_000),
                value(120, "MATURITY", "PESSIMISTIC", 6_800_000), value(120, "MATURITY", "BASE", 7_200_000),
                value(120, "MATURITY", "OPTIMISTIC", 7_600_000));
        return new RefundQuote(UUID.randomUUID(), option.optionId(), option.optionCode(),
                "DEMO".equals(mode) ? "DEMO_TEST_V1" : "actual-v1", TODAY, 100_000L, 30L, 60L, 120L,
                TODAY, TODAY.plusMonths(120), Map.of("currency", "KRW", "taxFeeAssumption", "NET",
                        "contractRelationship", "SELF"), schedule, "test-condition-hash", null, mode, values);
    }

    private RefundValue value(long month, String type, String scenario, long amount) {
        LocalDate date = TODAY.plusMonths(month);
        return new RefundValue(month, date, date, type, scenario, "payout-" + month, amount,
                "PESSIMISTIC".equals(scenario), null, false, true, 999L, 999L, Map.of());
    }
}
