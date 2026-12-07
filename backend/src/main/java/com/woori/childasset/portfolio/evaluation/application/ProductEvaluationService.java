package com.woori.childasset.portfolio.evaluation.application;

import static com.woori.childasset.portfolio.evaluation.application.ProductEvaluationResult.*;
import static com.woori.childasset.portfolio.product.application.EffectiveProductConditions.State.*;

import com.woori.childasset.portfolio.allocation.application.AllocationResult;
import com.woori.childasset.portfolio.allocation.application.AssetClass;
import com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceType;
import com.woori.childasset.portfolio.context.application.RecommendationContext;
import com.woori.childasset.portfolio.evaluation.application.ProductForecastCalculator.Forecast;
import com.woori.childasset.portfolio.product.application.EffectiveProductConditions;
import com.woori.childasset.portfolio.product.application.EffectiveProductConditions.Mode;
import com.woori.childasset.portfolio.product.application.ProductCatalogQuery;
import com.woori.childasset.portfolio.product.application.ProductConditionResolver;
import com.woori.childasset.portfolio.product.application.ProductSnapshot;
import com.woori.childasset.portfolio.product.application.ProductSnapshot.Option;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Period;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

@Service
public class ProductEvaluationService {
    private static final int PAGE_SIZE = 100;
    private static final MathContext PRECISION = MathContext.DECIMAL128;
    private static final List<AssetClass> ALLOCATION_ORDER = List.of(
            AssetClass.BOND_FUND, AssetClass.EQUITY_FUND, AssetClass.INSURANCE, AssetClass.SAVINGS, AssetClass.CASH);

    private final ProductCatalogQuery catalog;
    private final ProductConditionResolver resolver;
    private final ProductForecastCalculator calculator;

    public ProductEvaluationService(ProductCatalogQuery catalog, ProductConditionResolver resolver,
                                    ProductForecastCalculator calculator) {
        this.catalog = catalog;
        this.resolver = resolver;
        this.calculator = calculator;
    }

    public ProductEvaluationResult evaluate(RecommendationContext context, AllocationResult allocation, Mode mode,
                                            VerifiedFacts facts) {
        return evaluate(context, allocation, mode, facts, calculator);
    }

    /**
     * Structured attestations supplied by the caller for source restrictions and insurance contract conditions.
     * An option absent from this set has no verified source eligibility.
     */
    public record VerifiedFacts(Set<UUID> eligibleOptions, Set<String> insuranceConditionHashes,
                                FutureCashflow futureCashflow, boolean useDemoCatalogEligibility) {
        public VerifiedFacts(Set<UUID> eligibleOptions, Set<String> insuranceConditionHashes, FutureCashflow futureCashflow) {
            this(eligibleOptions, insuranceConditionHashes, futureCashflow, false);
        }

        public static VerifiedFacts forLocalDraft() {
            return new VerifiedFacts(Set.of(), Set.of(), FutureCashflow.UNAVAILABLE, true);
        }

        public VerifiedFacts {
            eligibleOptions = Set.copyOf(eligibleOptions);
            insuranceConditionHashes = Set.copyOf(insuranceConditionHashes);
            Objects.requireNonNull(futureCashflow);
        }
    }

    public ProductEvaluationResult evaluate(RecommendationContext context, AllocationResult allocation, Mode mode,
                                            VerifiedFacts facts, ProductForecastCalculator calculator) {
        return evaluate(context, allocation, mode, facts, calculator, null, true);
    }

    public enum SavingsMode { FIXED, FLEXIBLE }

    public record SavingsPreference(SavingsMode mode, int termMonths) {}

    public record AdjustmentInput(UUID productId, UUID optionId, AssetClass assetClass,
                                  EffectiveProductConditions conditions, int contractMonths,
                                  long monthlyKrw, int paymentMonths) {}

    public record AdjustmentForecast(ProductForecastCalculator.Outcome outcome, ProductSnapshot.RefundQuote refundQuote) {}

    public record SavingsPeriodOption(UUID optionId, int months, EffectiveProductConditions conditions) {}

    public java.util.Optional<SavingsPeriodOption> savingsPeriodOption(
            RecommendationContext context, Mode mode, UUID productId, String optionCode) {
        return (mode == Mode.DEMO ? catalog.findForDemoReview(productId) : catalog.findForActualRecommendation(productId))
                .filter(product -> context.catalog().version().equals(product.catalogVersion())
                        && AssetClass.SAVINGS.name().equals(product.assetClass()))
                .flatMap(product -> product.options().stream()
                        .filter(option -> optionCode.equals(option.optionCode()) && "ACTIVE".equals(option.status())
                                && option.termMonths() != null && option.termMonths() > 0)
                        .findFirst()
                        .map(option -> new SavingsPeriodOption(option.optionId(), Math.toIntExact(option.termMonths()),
                                resolver.resolve(product, option, mode, context.businessDate()))));
    }

    public AdjustmentForecast forecastAdjustment(RecommendationContext context, AllocationResult.RiskAmounts limits,
                                                 Mode mode, VerifiedFacts facts, AdjustmentInput edited) {
        try {
            var product = (mode == Mode.DEMO ? catalog.findForDemoReview(edited.productId())
                    : catalog.findForActualRecommendation(edited.productId()))
                    .filter(value -> context.catalog().version().equals(value.catalogVersion())
                            && edited.assetClass().name().equals(value.assetClass()))
                    .orElseThrow(() -> new Excluded("PRODUCT_UNAVAILABLE"));
            var option = product.options().stream().filter(value -> edited.optionId().equals(value.optionId())).findFirst()
                    .orElseThrow(() -> new Excluded("OPTION_UNAVAILABLE"));
            var current = resolver.resolve(product, option, mode, context.businessDate());
            boolean insurance = edited.assetClass() == AssetClass.INSURANCE;
            boolean fixture = insurance && mode == Mode.DEMO && product.refundQuotes().stream()
                    .anyMatch(quote -> option.optionId().equals(quote.optionId()) && resolver.permitsFixture(product, quote));
            require("ACTIVE".equals(product.status()) && ("ACTIVE".equals(option.status()) || fixture), "INACTIVE_OPTION");
            require(justTrue(current, "sale_available") && (mode == Mode.DEMO || product.sourceVerified()), "SALE_UNAVAILABLE");
            Integer applicantAge = age(context);
            verifyEligibility(current, product, option, facts, applicantAge, fixture);
            var snapshot = edited.conditions();
            int payments = edited.paymentMonths();
            require(payments > 0 && payments <= context.target().remainingMonths(), "TERM_EXCEEDS_TARGET");
            require(allowedAmount(snapshot, edited.monthlyKrw(), payments) == edited.monthlyKrw()
                    && allowedAmount(current, edited.monthlyKrw(), payments) == edited.monthlyKrw(), "AMOUNT_OUT_OF_RANGE");
            int months = insurance ? edited.contractMonths() : payments;
            if (!insurance) {
                validateEditedTerm(snapshot, months);
                validateEditedTerm(current, months);
            }
            var refund = insurance ? insurance(context, limits, facts, mode, product, option, current,
                    edited.monthlyKrw(), applicantAge, months, payments) : null;
            var quote = refund == null ? null : refund.quote();
            return new AdjustmentForecast(calculator.calculate(new ProductForecastCalculator.Input(option.optionId(),
                    edited.assetClass(), edited.monthlyKrw(), context.businessDate(), context.target().targetDate(),
                    months, snapshot, quote)), quote);
        } catch (Excluded excluded) {
            return new AdjustmentForecast(new ProductForecastCalculator.Unavailable(excluded.getMessage()), null);
        }
    }

    private static void validateEditedTerm(EffectiveProductConditions conditions, int months) {
        if (conditions.field("term_months").state() == NOT_APPLICABLE) {
            return;
        }
        int fixed = positiveInt(conditions, "term_months");
        int minimum = conditions.value("min_term_months") == null ? fixed : positiveInt(conditions, "min_term_months");
        int maximum = conditions.value("max_term_months") == null ? fixed : positiveInt(conditions, "max_term_months");
        require(months >= minimum && months <= maximum, "TERM_OUT_OF_RANGE");
    }

    public ProductEvaluationResult evaluateForRecommendation(RecommendationContext context, AllocationResult allocation,
                                                            Mode mode, VerifiedFacts facts, @Nullable SavingsPreference savings,
                                                            boolean includeInsurance) {
        return evaluate(context, allocation, mode, facts, calculator, savings, includeInsurance);
    }

    private ProductEvaluationResult evaluate(RecommendationContext context, AllocationResult allocation, Mode mode,
                                             VerifiedFacts facts, ProductForecastCalculator calculator,
                                             @Nullable SavingsPreference savings, boolean includeInsurance) {
        validateAllocation(context, allocation);
        var products = loadProducts(context.catalog().version(), mode);
        var budgets = new EnumMap<AssetClass, Long>(AssetClass.class);
        budgets.putAll(allocation.allocatedByAssetKrw());
        var finalAllocations = new EnumMap<AssetClass, AssetAllocation>(AssetClass.class);
        var candidates = new ArrayList<Candidate>();
        var exclusions = new ArrayList<Exclusion>();
        long unallocated = allocation.unallocatedKrw();

        for (var asset : ALLOCATION_ORDER) {
            long amount = budgets.getOrDefault(asset, 0L);
            long retained = 0;
            if (amount > 0) {
                var eligible = new ArrayList<Evaluated>();
                for (var product : products) {
                    if (!asset.name().equals(product.assetClass())) {
                        continue;
                    }
                    for (var option : product.options()) {
                        try {
                            require(includeInsurance || asset != AssetClass.INSURANCE, "INS_HOUSEHOLD_BUDGET");
                            eligible.add(evaluateOption(context, allocation, facts, mode, calculator,
                                    asset, product, option, amount, savings));
                        } catch (Excluded excluded) {
                            exclusions.add(new Exclusion(product.productId(), option.optionId(), amount,
                                    excluded.getMessage()));
                        }
                    }
                }
                var applicableFlexibility = eligible.stream().filter(item -> item.flexibility() != null)
                        .map(Evaluated::group).collect(java.util.stream.Collectors.toSet());
                eligible.removeIf(item -> {
                    if (item.flexibility() != null || !applicableFlexibility.contains(item.group())) {
                        return false;
                    }
                    exclusions.add(new Exclusion(item.productId(), item.optionId(), amount,
                            "INCONSISTENT_FLEXIBILITY"));
                    return true;
                });
                retained = eligible.stream().mapToLong(Evaluated::amount).max().orElse(0);
                candidates.addAll(score(eligible, retained, context.profile().preferenceType(), facts.futureCashflow()));
            }

            long initial = allocation.allocatedByAssetKrw().getOrDefault(asset, 0L);
            long excess = amount - retained;
            finalAllocations.put(asset, new AssetAllocation(initial, amount - initial, excess, retained));
            switch (asset) {
                case CASH -> unallocated = Math.addExact(unallocated, excess);
                case SAVINGS -> budgets.merge(AssetClass.CASH, excess, Math::addExact);
                default -> budgets.merge(AssetClass.SAVINGS, excess, Math::addExact);
            }
        }
        Status status = unallocated == allocation.monthlyBudgetKrw() ? Status.BLOCKED
                : unallocated > 0 ? Status.PARTIAL : Status.COMPLETED;
        return new ProductEvaluationResult(status, allocation.policy(), allocation.monthlyBudgetKrw(),
                finalAllocations, unallocated, context.householdBudget(), candidates, exclusions);
    }

    private List<ProductSnapshot> loadProducts(String version, Mode mode) {
        var products = new ArrayList<ProductSnapshot>();
        for (int offset = 0; ; offset = Math.addExact(offset, PAGE_SIZE)) {
            var page = catalog.findActualRecommendationPage(offset, PAGE_SIZE);
            for (var product : page) {
                if (version.equals(product.catalogVersion())) {
                    var snapshot = mode == Mode.DEMO ? catalog.findForDemoReview(product.productId()).orElseThrow()
                            : product;
                    if (!version.equals(snapshot.catalogVersion())) {
                        throw new IllegalStateException("Catalog version changed during evaluation");
                    }
                    products.add(snapshot);
                }
            }
            if (page.size() < PAGE_SIZE) {
                return products;
            }
        }
    }

    private Evaluated evaluateOption(RecommendationContext ctx, AllocationResult allocation, VerifiedFacts facts,
                                     Mode mode, ProductForecastCalculator calculator, AssetClass asset,
                                     ProductSnapshot product, Option option, long amount, @Nullable SavingsPreference savings) {
        var conditions = resolver.resolve(product, option, mode, ctx.businessDate());
        boolean insurance = asset == AssetClass.INSURANCE;
        boolean fixture = insurance && mode == Mode.DEMO && product.refundQuotes().stream()
                .anyMatch(quote -> option.optionId().equals(quote.optionId()) && resolver.permitsFixture(product, quote));
        require("ACTIVE".equals(product.status()) && ("ACTIVE".equals(option.status()) || fixture),
                "INACTIVE_OPTION");
        require(justTrue(conditions, "sale_available"), "SALE_UNAVAILABLE");
        require(mode == Mode.DEMO || product.sourceVerified(), "SOURCE_UNVERIFIED");
        Integer age = age(ctx);
        verifyEligibility(conditions, product, option, facts, age, fixture);

        String paymentType = text(conditions, "payment_type");
        require(Set.of("FIXED", "FLEXIBLE", "MONTHLY").contains(paymentType), "PAYMENT_TYPE");
        require("MONTHLY".equals(conditions.value("payment_cycle")), "PAYMENT_CYCLE");
        int months = calculationMonths(ctx, asset, conditions);
        if (asset == AssetClass.SAVINGS && savings != null) {
            require(savings.mode().name().equals(paymentType) && savings.termMonths() == months,
                    "SAVINGS_PREFERENCE_MISMATCH");
        }
        int paymentMonths = insurance ? positiveInt(conditions, "payment_term_months") : months;
        long applicable = allowedAmount(conditions, amount, paymentMonths);
        require(applicable > 0, "AMOUNT_BELOW_MINIMUM");

        Integer riskGrade = null;
        if (asset == AssetClass.BOND_FUND || asset == AssetClass.EQUITY_FUND) {
            int grade = positiveInt(conditions, "risk_grade");
            require(grade <= 6 && conditions.fundReturns() != null
                    && justTrue(conditions, "installment_available"), "FUND_DATA");
            riskGrade = grade;
        }
        var refund = insurance ? insurance(ctx, allocation.riskCapAmountsKrw(), facts, mode, product, option, conditions,
                applicable, age, months, paymentMonths) : null;
        var stability = stability(conditions, riskGrade, refund);
        var flexibility = flexibility(conditions);
        var liquidity = liquidity(conditions, asset, refund);
        if (!insurance) {
            verifyCashAvailability(ctx, asset, months);
        }

        var input = new ProductForecastCalculator.Input(option.optionId(), asset, applicable, ctx.businessDate(),
                ctx.target().targetDate(), months, conditions, refund == null ? null : refund.quote());
        var result = calculator.calculate(input);
        if (!(result instanceof Forecast forecast)) {
            throw new Excluded("FORECAST_UNAVAILABLE: " + ((ProductForecastCalculator.Unavailable) result).reason());
        }
        require(forecast.principalKrw() > 0 && forecast.pessimisticNetKrw() >= 0
                && forecast.pessimisticNetKrw() <= forecast.baseNetKrw()
                && forecast.baseNetKrw() <= forecast.optimisticNetKrw()
                && forecast.availableOn() != null && !forecast.availableOn().isAfter(ctx.target().targetDate())
                && (forecast.comparableCostKrw() == null || forecast.comparableCostKrw() >= 0)
                && forecast.calculationVersion() != null && !forecast.calculationVersion().isBlank(),
                "INVALID_FORECAST");
        BigDecimal rawReturn;
        InsuranceComparison insuranceGroup = null;
        if (refund != null) {
            require(forecast.guaranteedAnnualIrr() != null && forecast.principalKrw() == refund.principal()
                    && forecast.pessimisticNetKrw() == refund.guaranteedNet()
                    && forecast.baseNetKrw() == refund.baseNet()
                    && forecast.optimisticNetKrw() == refund.optimisticNet(), "INVALID_INSURANCE_FORECAST");
            rawReturn = forecast.guaranteedAnnualIrr();
            var contract = (Map<?, ?>) refund.quote().contractConditionSnapshot();
            insuranceGroup = new InsuranceComparison(applicable, ctx.target().targetDate(), paymentMonths,
                    "KRW", contract.get("taxFeeAssumption").toString(), "PESSIMISTIC_GUARANTEED");
        } else {
            rawReturn = BigDecimal.valueOf(forecast.baseNetKrw()).subtract(BigDecimal.valueOf(forecast.principalKrw()))
                    .divide(BigDecimal.valueOf(forecast.principalKrw()), PRECISION);
        }
        return new Evaluated(product.productId(), option.optionId(), product.productCode(), option.optionCode(), applicable,
                new ComparisonGroup(asset, paymentType, months, riskGrade, insuranceGroup), stability,
                flexibility, liquidity, rawReturn, conditions, refund, forecast);
    }

    private void verifyEligibility(EffectiveProductConditions c, ProductSnapshot product, Option option,
                                          VerifiedFacts facts, Integer age, boolean fixture) {
        boolean demo = c.value("demo_minimum_age") instanceof Number;
        if (demo) {
            require(age != null && age >= longValue(c, "demo_minimum_age"), "DEMO_AGE");
            require("SELF".equals(c.value("demo_relationship")), "DEMO_RELATIONSHIP");
        }
        if (facts.eligibleOptions().contains(option.optionId())) {
            return;
        }
        boolean hasOptionRules = option.rules().get("eligibilityRules") instanceof Map<?, ?> rules
                && !rules.isEmpty() && !(fixture && "DEMO".equals(rules.get("dataMode"))
                && Boolean.TRUE.equals(rules.get("fixtureOnly"))
                && rules.keySet().stream().allMatch(Set.of("dataMode", "fixtureOnly", "insuredAge")::contains));
        if (demo && facts.useDemoCatalogEligibility() && !hasOptionRules && resolver.permitsDemoEligibility(product, option)) {
            return;
        }
        boolean hasKnownProductRules = product.eligibilityRule() != null
                && (!(product.eligibilityRule() instanceof Map<?, ?> rules)
                || (!rules.isEmpty() && !"UNKNOWN".equals(rules.get("status"))));
        require(demo && !hasKnownProductRules && !hasOptionRules
                && c.value("contract_eligibility_rule") == null && c.value("eligible_age_range") == null,
                "ELIGIBILITY_UNVERIFIED");
    }

    private static Integer age(RecommendationContext context) {
        var applicant = context.applicantFacts();
        return applicant == null || applicant.birthDate() == null || applicant.birthDate().isAfter(context.businessDate())
                ? null : Period.between(applicant.birthDate(), context.businessDate()).getYears();
    }

    private static int calculationMonths(RecommendationContext ctx, AssetClass asset, EffectiveProductConditions c) {
        int remaining = ctx.target().remainingMonths();
        if (c.field("term_months").state() == NOT_APPLICABLE
                && asset != AssetClass.SAVINGS && asset != AssetClass.INSURANCE) {
            return remaining;
        }
        int term = positiveInt(c, "term_months");
        if (c.value("min_term_months") != null) {
            require(term >= positiveInt(c, "min_term_months"), "TERM_BELOW_MINIMUM");
        }
        if (c.value("max_term_months") != null) {
            require(term <= positiveInt(c, "max_term_months"), "TERM_ABOVE_MAXIMUM");
        }
        if (asset != AssetClass.INSURANCE) {
            require(term <= remaining, "TERM_EXCEEDS_TARGET");
        }
        return term;
    }

    private static long allowedAmount(EffectiveProductConditions c, long amount, int paymentMonths) {
        long minimum = c.field("min_monthly_krw").state() == NOT_APPLICABLE ? 0 : longValue(c, "min_monthly_krw");
        if (c.field("min_initial_amount").state() == KNOWN || c.field("min_initial_amount").state() == DEMO_ASSUMPTION) {
            minimum = Math.max(minimum, longValue(c, "min_initial_amount"));
        }
        long maxMonthly = upperLimit(c, "max_monthly_krw");
        long maxTotal = upperLimit(c, "max_total_krw");
        long applicable = Math.min(amount, Math.min(maxMonthly, maxTotal == Long.MAX_VALUE
                ? Long.MAX_VALUE : maxTotal / paymentMonths));
        return applicable < minimum ? 0 : applicable;
    }

    private static long upperLimit(EffectiveProductConditions c, String key) {
        return switch (c.field(key).state()) {
            case NOT_APPLICABLE, UNLIMITED -> Long.MAX_VALUE;
            default -> longValue(c, key);
        };
    }

    private InsuranceRefundEvaluation insurance(RecommendationContext ctx, AllocationResult.RiskAmounts limits,
                                                VerifiedFacts facts, Mode mode, ProductSnapshot product, Option option,
                                                EffectiveProductConditions c, long amount, Integer age,
                                                int term, int payments) {
        require(ctx.target().remainingMonths() >= 120 && payments <= term, "INS_TERM");
        require(ctx.profile().incomeStabilityScore() != null && ctx.profile().incomeStabilityScore() >= 3
                && facts.futureCashflow() != FutureCashflow.SHORTFALL, "INS_CASHFLOW");
        require("KRW".equals(c.value("currency_code")) && Boolean.FALSE.equals(c.value("is_variable")),
                "INS_DATA");
        var budget = ctx.householdBudget();
        require(ctx.budgetComparison() != RecommendationContext.BudgetComparison.UNAVAILABLE && budget != null
                && budget.basis() == RecommendationContext.BudgetBasis.BEFORE_SERVICE_PAYMENTS
                && budget.availableKrw() != null && budget.otherConfirmedPaymentsKrw() != null
                && budget.unrepresentedObligationsKrw() != null && budget.otherConfirmedPaymentsKrw() >= 0
                && budget.unrepresentedObligationsKrw() >= 0, "INS_CASHFLOW");
        long householdCapacity;
        try {
            householdCapacity = Math.subtractExact(Math.subtractExact(budget.availableKrw(),
                    budget.otherConfirmedPaymentsKrw()), budget.unrepresentedObligationsKrw());
        } catch (ArithmeticException overflow) {
            throw new Excluded("INS_CASHFLOW");
        }
        require(amount <= householdCapacity && amount <= limits.insuranceKrw(), "INS_CASHFLOW");
        require(age != null, "INS_ELIGIBILITY");

        for (var quote : product.refundQuotes()) {
            if (!option.optionId().equals(quote.optionId()) || !Objects.equals(quote.monthlyPremiumKrw(), amount)
                    || !Objects.equals(quote.insuredAge(), age.longValue()) || !Objects.equals(quote.premiumTermMonths(), (long) payments)
                    || !Objects.equals(quote.contractTermMonths(), (long) term) || quote.asOf().isAfter(ctx.businessDate())
                    || !ctx.businessDate().equals(quote.contractStartDate())
                    || !quote.contractStartDate().plusMonths(term).equals(quote.maturityDate())
                    || !(quote.contractConditionSnapshot() instanceof Map<?, ?> contract)
                    || !"KRW".equals(contract.get("currency")) || !(contract.get("taxFeeAssumption") instanceof String tax)
                    || tax.isBlank()) {
                continue;
            }
            if (quote.isDemo()) {
                if (mode != Mode.DEMO || !resolver.permitsFixture(product, quote)
                        || (!facts.useDemoCatalogEligibility() && "DEMO_DAILY_V1".equals(quote.quoteVersion()))
                        || !(c.value("demo_insured_age") instanceof Number demoAge) || demoAge.intValue() != age
                        || !Objects.equals(c.value("demo_relationship"), contract.get("contractRelationship"))) {
                    continue;
                }
            } else if (!"ACTIVE".equals(option.status()) || !"ACTUAL".equals(quote.dataMode())
                    || !facts.insuranceConditionHashes().contains(quote.conditionHash())) {
                continue;
            }
            try {
                var result = InsuranceRefundEvaluation.evaluate(quote, ctx.target().targetDate(), amount, payments);
                if (result != null) {
                    return result;
                }
            } catch (ArithmeticException | java.time.DateTimeException invalidQuote) {
                // Try any other quote matching the same contract.
            }
        }
        throw new Excluded("INS_REFUND");
    }

    private static void verifyCashAvailability(RecommendationContext ctx, AssetClass asset, int months) {
        if (asset == AssetClass.SAVINGS) {
            require(!ctx.businessDate().plusMonths(months).isAfter(ctx.target().targetDate()), "PAYOUT_AFTER_TARGET");
        }
    }

    private static BigDecimal stability(EffectiveProductConditions c, Integer grade, InsuranceRefundEvaluation refund) {
        if (grade != null) {
            return BigDecimal.valueOf(grade * 15L);
        }
        boolean protectedDeposit = bool(c, "deposit_protected");
        if (refund != null) {
            return BigDecimal.valueOf(protectedDeposit ? 70 : 50)
                    .add(refund.earlyRatio().min(BigDecimal.ONE).multiply(BigDecimal.valueOf(30)));
        }
        require(protectedDeposit && bool(c, "principal_guaranteed"), "STABILITY_UNVERIFIED");
        return BigDecimal.valueOf(100);
    }

    private static BigDecimal flexibility(EffectiveProductConditions c) {
        var keys = List.of("payment_changeable", "payment_suspendable", "additional_payment_allowed");
        if (keys.stream().allMatch(key -> c.field(key).state() == NOT_APPLICABLE)) {
            return null;
        }
        int value = 0;
        for (int i = 0; i < keys.size(); i++) {
            String key = keys.get(i);
            if (c.field(key).state() != NOT_APPLICABLE && bool(c, key)) {
                value += i == 2 ? 20 : 40;
            }
        }
        return BigDecimal.valueOf(value);
    }

    private static BigDecimal liquidity(EffectiveProductConditions c, AssetClass asset, InsuranceRefundEvaluation refund) {
        boolean fund = asset == AssetClass.BOND_FUND || asset == AssetClass.EQUITY_FUND;
        boolean partial = bool(c, fund ? "partial_redemption_allowed" : "partial_withdrawal_allowed");
        boolean full = partial || bool(c, fund ? "full_redemption_allowed"
                : asset == AssetClass.CASH ? "full_withdrawal_allowed" : "early_termination_allowed");
        if (!full) {
            return BigDecimal.ZERO;
        }
        long days = longValue(c, "settlement_days");
        boolean penalty;
        if (refund != null && "REFUND_LOSS".equals(c.value("withdrawal_penalty"))) {
            penalty = refund.earlyLoss();
            for (var value : refund.quote().refundValues()) {
                if ("SURRENDER".equals(value.payoutType()) && "PESSIMISTIC".equals(value.scenario())
                        && Set.of(12L, 36L, 60L).contains(value.elapsedMonths())) {
                    require(value.availableOn() != null && !value.availableOn().isBefore(value.refundDate()), "INS_REFUND");
                    days = Math.max(days, java.time.temporal.ChronoUnit.DAYS.between(value.refundDate(), value.availableOn()));
                }
            }
        } else if (refund != null && refund.earlyLoss()) {
            penalty = true;
        } else {
            String key = switch (asset) {
                case CASH -> "withdrawal_rule";
                case SAVINGS -> "early_termination_rate_rule";
                case INSURANCE -> "withdrawal_penalty";
                default -> "redemption_fee_rule";
            };
            var rule = c.value(key);
            if (rule instanceof Map<?, ?> map) {
                rule = map.get("penalty");
            }
            require(rule instanceof Boolean, "LIQUIDITY_UNVERIFIED");
            penalty = (Boolean) rule;
        }
        return BigDecimal.valueOf((partial ? 40 : 20) + (days == 0 ? 30 : days <= 3 ? 20 : 0)
                + (penalty ? 10 : 30));
    }

    private static List<Candidate> score(List<Evaluated> eligible, long retained, PreferenceType preference,
                                         FutureCashflow futureCashflow) {
        var groups = new LinkedHashMap<ComparisonGroup, List<Evaluated>>();
        eligible.forEach(item -> groups.computeIfAbsent(item.group(), key -> new ArrayList<>()).add(item));
        var candidates = new ArrayList<Candidate>();
        for (var group : groups.values()) {
            var min = group.stream().map(Evaluated::rawReturn).min(BigDecimal::compareTo).orElseThrow();
            var max = group.stream().map(Evaluated::rawReturn).max(BigDecimal::compareTo).orElseThrow();
            var ranked = new ArrayList<Candidate>();
            for (var item : group) {
                BigDecimal r = min.compareTo(max) == 0 ? BigDecimal.valueOf(50)
                        : item.rawReturn().subtract(min).multiply(BigDecimal.valueOf(100))
                                .divide(max.subtract(min), PRECISION);
                var scores = new Scores(item.stability(), item.flexibility(), r, item.liquidity(),
                        weighted(item.stability(), item.flexibility(), r, item.liquidity(), preference));
                var refund = item.refund() == null ? null : item.refund().quote();
                ranked.add(new Candidate(item.productId(), item.optionId(), item.productCode(), item.optionCode(),
                        retained, item.amount(),
                        retained - item.amount(), item.group(), scores, refund == null ? BudgetCheck.NOT_APPLICABLE
                                : BudgetCheck.RECHECK_ACTUAL_COMBINATION, refund == null ? FutureCashflow.NOT_APPLICABLE : futureCashflow,
                        item.conditions(), refund, item.forecast()));
            }
            var order = Comparator.comparing((Candidate candidate) -> candidate.scores().wsm(),
                    Comparator.reverseOrder());
            if (ranked.stream().allMatch(candidate -> candidate.forecast().comparableCostKrw() != null)) {
                order = order.thenComparingLong(candidate -> candidate.forecast().comparableCostKrw());
            }
            ranked.sort(order.thenComparing(Candidate::productId).thenComparing(Candidate::optionId));
            candidates.addAll(ranked);
        }
        return candidates;
    }

    private static BigDecimal weighted(BigDecimal s, BigDecimal f, BigDecimal r, BigDecimal l,
                                       PreferenceType preference) {
        int[] weights = switch (preference) {
            case STABILITY_FIRST -> new int[]{40, 20, 20, 20};
            case FLEXIBILITY_FIRST -> new int[]{20, 40, 20, 20};
            case RETURN_FIRST -> new int[]{20, 20, 40, 20};
            case LIQUIDITY_FIRST -> new int[]{20, 20, 20, 40};
            case BALANCED -> new int[]{25, 25, 25, 25};
        };
        BigDecimal[] scores = {s, f, r, l};
        BigDecimal sum = BigDecimal.ZERO;
        int total = 0;
        for (int i = 0; i < scores.length; i++) {
            if (scores[i] != null) {
                sum = sum.add(scores[i].multiply(BigDecimal.valueOf(weights[i])));
                total += weights[i];
            }
        }
        return sum.divide(BigDecimal.valueOf(total), PRECISION);
    }

    private static void validateAllocation(RecommendationContext ctx, AllocationResult allocation) {
        if (allocation.monthlyBudgetKrw() != ctx.target().monthlyBudgetKrw()
                || allocation.monthlyBudgetKrw() <= 0 || !allocation.policy().id().equals(ctx.policyVersionId())
                || !allocation.policy().versionCode().equals(ctx.policyVersionCode())) {
            throw new IllegalArgumentException("Allocation and recommendation context differ");
        }
        long total = allocation.unallocatedKrw();
        if (total < 0) {
            throw new IllegalArgumentException("Unallocated amount must be nonnegative");
        }
        for (long amount : allocation.allocatedByAssetKrw().values()) {
            if (amount < 0) {
                throw new IllegalArgumentException("Allocated amount must be nonnegative");
            }
            total = Math.addExact(total, amount);
        }
        if (total != allocation.monthlyBudgetKrw()) {
            throw new IllegalArgumentException("Allocation does not conserve the budget");
        }
        var amounts = allocation.allocatedByAssetKrw();
        long equity = amounts.getOrDefault(AssetClass.EQUITY_FUND, 0L);
        long investment = Math.addExact(equity, amounts.getOrDefault(AssetClass.BOND_FUND, 0L));
        long insurance = amounts.getOrDefault(AssetClass.INSURANCE, 0L);
        var caps = allocation.riskCapAmountsKrw();
        if (equity > caps.equityKrw() || investment > caps.investmentKrw()
                || insurance > caps.insuranceKrw() || Math.addExact(investment, insurance) > caps.combinedKrw()) {
            throw new IllegalArgumentException("Allocation exceeds the F03 risk caps");
        }
    }

    private static boolean justTrue(EffectiveProductConditions c, String key) {
        return Boolean.TRUE.equals(c.value(key));
    }

    private static boolean bool(EffectiveProductConditions c, String key) {
        require(c.value(key) instanceof Boolean, "UNKNOWN_" + key);
        return (Boolean) c.value(key);
    }

    private static String text(EffectiveProductConditions c, String key) {
        require(c.value(key) instanceof String, "UNKNOWN_" + key);
        return (String) c.value(key);
    }

    private static long longValue(EffectiveProductConditions c, String key) {
        require(c.value(key) instanceof Number, "UNKNOWN_" + key);
        try {
            long value = new BigDecimal(c.value(key).toString()).longValueExact();
            require(value >= 0, "INVALID_" + key);
            return value;
        } catch (ArithmeticException | NumberFormatException invalid) {
            throw new Excluded("INVALID_" + key);
        }
    }

    private static int positiveInt(EffectiveProductConditions c, String key) {
        long value = longValue(c, key);
        require(value > 0 && value <= Integer.MAX_VALUE, "INVALID_" + key);
        return (int) value;
    }

    private static void require(boolean condition, String reason) {
        if (!condition) {
            throw new Excluded(reason);
        }
    }

    private record Evaluated(UUID productId, UUID optionId, String productCode, String optionCode,
                             long amount, ComparisonGroup group, BigDecimal stability,
                             BigDecimal flexibility, BigDecimal liquidity, BigDecimal rawReturn,
                             EffectiveProductConditions conditions, InsuranceRefundEvaluation refund, Forecast forecast) {}

    private static final class Excluded extends RuntimeException {
        private Excluded(String reason) {
            super(reason);
        }
    }
}
