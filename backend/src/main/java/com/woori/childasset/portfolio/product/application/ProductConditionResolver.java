package com.woori.childasset.portfolio.product.application;

import static com.woori.childasset.portfolio.product.application.DemoProductPolicies.*;
import static com.woori.childasset.portfolio.product.application.EffectiveProductConditions.State.*;

import com.woori.childasset.portfolio.product.application.EffectiveProductConditions.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class ProductConditionResolver {
    private final DemoProductPolicies policies;

    public ProductConditionResolver(DemoProductPolicies policies) {
        this.policies = policies;
    }

    public EffectiveProductConditions resolve(ProductSnapshot product, ProductSnapshot.Option option,
                                               Mode mode, LocalDate businessDate) {
        var source = new LinkedHashMap<String, Object>();
        product.terms().forEach((key, value) -> source.put(snakeCase(key), value));
        option.rules().forEach((key, value) -> {
            if (value != null) {
                source.put(snakeCase(key), value);
            }
        });
        source.put("payment_type", option.paymentType());
        source.put("term_months", option.termMonths());
        source.put("payment_term_months", option.paymentTermMonths());
        source.put("min_monthly_krw", option.minMonthlyKrw());
        source.put("max_monthly_krw", option.maxMonthlyKrw());
        source.put("max_total_krw", option.maxTotalKrw());
        source.put("base_annual_rate", option.baseAnnualRate());
        source.put("sale_available", product.saleAvailable());

        var fields = new LinkedHashMap<String, Condition>();
        var assumptions = new LinkedHashMap<String, AppliedAssumption>();
        boolean designated = mode == Mode.DEMO && policies.designated(product.productCode());
        boolean fund = "FUND".equals(product.category());
        var defaults = new LinkedHashMap<String, Object>();
        copy(defaults, policyMap(OPTIONS, "common"));
        copy(defaults, policyMap(OPTIONS, fund ? "fund" : product.assetClass()));
        if ("SAVINGS".equals(product.assetClass())) {
            if ("FLEXIBLE".equals(option.paymentType())) {
                copy(defaults, policyMap(OPTIONS, "flexible"));
                defaults.put("min_additional_amount", policyMap(OPTIONS, "CASH").get("min_additional_amount"));
            } else if ("FIXED".equals(option.paymentType())) {
                copy(defaults, policyMap(OPTIONS, "fixed"));
            }
        } else if (fund || "CASH".equals(product.assetClass())) {
            copy(defaults, policyMap(OPTIONS, "flexible"));
        }
        defaults.keySet().forEach(key -> source.putIfAbsent(key, null));
        var insurance = designated && "INSURANCE".equals(product.assetClass())
                ? policyMap(INSURANCE, "conditions") : Map.of();
        insurance.keySet().forEach(key -> source.putIfAbsent(key.toString(), null));

        source.forEach((key, value) -> {
            Object metadata = option.fieldProvenance().getOrDefault(key, product.sourceAttributes().get(key));
            Object status = map(metadata).get("status");
            fields.put(key, interpret(key, value, status, mode, defaults, insurance, assumptions));
        });
        if (designated && product.saleAvailable() == null
                && Boolean.TRUE.equals(policies.policy(ELIGIBILITY).get("demoSaleAvailable"))) {
            assume(fields, assumptions, "sale_available", ELIGIBILITY, true);
        }
        if (designated) {
            applyApprovedOptionConditions(product, option, defaults, fields, assumptions);
            var eligibility = policies.policy(ELIGIBILITY);
            assume(fields, assumptions, "demo_minimum_age", ELIGIBILITY, eligibility.get("minimumAge"));
            assume(fields, assumptions, "demo_relationship", ELIGIBILITY, eligibility.get("relationship"));
            if ("INSURANCE".equals(product.assetClass())) {
                assume(fields, assumptions, "demo_insured_age", ELIGIBILITY, eligibility.get("insuredAge"));
            }
        }

        var returns = fund ? resolveReturns(product, option, mode, businessDate, assumptions) : null;
        return new EffectiveProductConditions(fields, returns, assumptions);
    }

    private void applyApprovedOptionConditions(ProductSnapshot product, ProductSnapshot.Option option,
                                                Map<String, Object> defaults, Map<String, Condition> fields,
                                                Map<String, AppliedAssumption> assumptions) {
        var configured = policies.approvedOption(product, option);
        if (configured.get("reuse") instanceof List<?> keys) {
            for (Object key : keys) {
                String field = key.toString();
                assumeIfUnknown(fields, assumptions, field, defaults.get(field));
            }
        }
        map(configured.get("whenUnknown")).forEach((key, value) ->
                assumeIfUnknown(fields, assumptions, key.toString(), value));
        map(configured.get("override")).forEach((key, value) ->
                assume(fields, assumptions, key.toString(), OPTIONS, value));
    }

    private static void assumeIfUnknown(Map<String, Condition> fields, Map<String, AppliedAssumption> assumptions,
                                        String key, Object value) {
        var current = fields.get(key);
        if (current == null || current.state() == UNKNOWN) {
            assume(fields, assumptions, key, OPTIONS, value);
        }
    }

    public boolean permitsDemoEligibility(ProductSnapshot product, ProductSnapshot.Option option) {
        return policies.designated(product.productCode())
                && Boolean.TRUE.equals(policies.approvedOption(product, option).get("assumeEligibleApplicant"));
    }

    public boolean permitsFixture(ProductSnapshot product, ProductSnapshot.RefundQuote quote) {
        return policies.permitsFixture(product, quote);
    }

    private Condition interpret(String key, Object value, Object status, Mode mode, Map<String, Object> defaults,
                                Map<?, ?> insurance, Map<String, AppliedAssumption> assumptions) {
        State state = switch (String.valueOf(status)) {
            case "N/A", "NA", "NOT_APPLICABLE" -> NOT_APPLICABLE;
            case "UNLIMITED" -> UNLIMITED;
            case "DEMO_ASSUMPTION" -> DEMO_ASSUMPTION;
            case "UNKNOWN" -> UNKNOWN;
            default -> value == null ? UNKNOWN : KNOWN;
        };
        if (state == KNOWN) {
            return new Condition(state, value);
        }
        if (state == NOT_APPLICABLE || state == UNLIMITED) {
            return new Condition(state, null);
        }
        if (mode == Mode.DEMO && ("UNKNOWN".equals(status) || state == DEMO_ASSUMPTION)) {
            Object fallback = defaults.get(key);
            String policy = OPTIONS;
            if (insurance.containsKey(key)) {
                fallback = insurance.get(key);
                policy = INSURANCE;
            }
            if (fallback != null) {
                assumptions.put(key, new AppliedAssumption(policy, fallback));
                return assumed(fallback);
            }
        }
        return new Condition(UNKNOWN, null);
    }

    private FundReturns resolveReturns(ProductSnapshot product, ProductSnapshot.Option option, Mode mode,
                                       LocalDate date, Map<String, AppliedAssumption> assumptions) {
        var source = map(option.returnScenarioRules());
        if (!source.isEmpty() && !"UNKNOWN".equals(source.get("status"))) {
            if (!Boolean.TRUE.equals(source.get("approved")) || !"ACTUAL".equals(source.get("dataMode"))) {
                return null;
            }
            return parseReturns(source, source, source.get("policyVersion"), date);
        }
        if (mode == Mode.STRICT || option.returnScenarioRules() == null) {
            return null;
        }
        var policy = policies.policy(FUND);
        var returns = parseReturns(map(policy.get(product.assetClass())), policy, FUND, date);
        if (returns != null) {
            assumptions.put("return_scenario_rules", new AppliedAssumption(FUND, returns));
        }
        return returns;
    }

    private FundReturns parseReturns(Map<?, ?> rates, Map<?, ?> metadata, Object version, LocalDate date) {
        try {
            var pessimistic = new BigDecimal(rates.get("pessimistic").toString());
            var base = new BigDecimal(rates.get("base").toString());
            var optimistic = new BigDecimal(rates.get("optimistic").toString());
            var asOf = LocalDate.parse(metadata.get("asOf").toString());
            if (pessimistic.compareTo(BigDecimal.ONE.negate()) <= 0 || pessimistic.compareTo(base) > 0
                    || base.compareTo(optimistic) > 0 || asOf.isAfter(date)
                    || !(metadata.get("source") instanceof String source) || source.isBlank()
                    || !(version instanceof String policyVersion) || policyVersion.isBlank()
                    || !(metadata.get("dataMode") instanceof String dataMode)
                    || !"ANNUAL_EFFECTIVE".equals(metadata.get("returnBasis"))
                    || !(metadata.get("feeIncluded") instanceof Boolean fee)
                    || !(metadata.get("taxIncluded") instanceof Boolean tax)) {
                return null;
            }
            return new FundReturns(pessimistic, base, optimistic, asOf, source, policyVersion, dataMode,
                    "ANNUAL_EFFECTIVE", fee, tax);
        } catch (IllegalArgumentException | NullPointerException | java.time.DateTimeException invalid) {
            return null;
        }
    }

    private Map<?, ?> policyMap(String policy, String key) {
        return map(policies.policy(policy).get(key));
    }

    private static void copy(Map<String, Object> target, Map<?, ?> entries) {
        entries.forEach((key, value) -> target.put(key.toString(), value));
    }

    private static String snakeCase(String name) {
        return name.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(java.util.Locale.ROOT);
    }

    private static void assume(Map<String, Condition> fields, Map<String, AppliedAssumption> assumptions,
                               String key, String policy, Object value) {
        if (value != null) {
            fields.put(key, assumed(value));
            assumptions.put(key, new AppliedAssumption(policy, value));
        }
    }

    private static Condition assumed(Object value) {
        return switch (value.toString()) {
            case "N/A" -> new Condition(NOT_APPLICABLE, null);
            case "UNLIMITED" -> new Condition(UNLIMITED, null);
            default -> new Condition(DEMO_ASSUMPTION, value);
        };
    }
}
