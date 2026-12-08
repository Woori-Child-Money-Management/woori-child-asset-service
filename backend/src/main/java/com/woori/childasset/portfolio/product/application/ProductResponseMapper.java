package com.woori.childasset.portfolio.product.application;

import com.woori.childasset.portfolio.product.api.dto.*;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Component
class ProductResponseMapper {

    private static final Set<String> INTERNAL_FUND_FIELDS =
            Set.of("historicalReturns", "fundAttributes", "returnAssumptions");
    private static final Set<String> PROVENANCE_FIELDS =
            Set.of("source", "sourceUrl", "source_url", "asOf", "as_of", "version", "basis");
    private static final Set<String> QUOTE_CONDITIONS = Set.of(
            "age", "insuredAge", "insured_age", "sex", "gender", "relationship", "contractRelationship",
            "contract_relationship", "paymentMode", "payment_mode", "currency", "currencyCode", "currency_code",
            "contractType", "contract_type", "insuredGender", "insured_gender");
    private static final Set<String> SCHEDULE_FIELDS = Set.of(
            "date", "paymentDate", "payment_date", "dueDate", "due_date", "amountKrw", "amount_krw",
            "premiumKrw", "premium_krw", "monthlyPremiumKrw", "monthly_premium_krw", "month", "months", "count",
            "installment", "frequency", "cycle", "startDate", "start_date", "endDate", "end_date",
            "paymentCount", "payment_count", "paymentCycle", "payment_cycle", "payments", "schedule",
            "paymentTermMonths", "payment_term_months", "firstPaymentDate", "first_payment_date",
            "lastPaymentDate", "last_payment_date");
    private static final Pattern CAMEL_BOUNDARY = Pattern.compile("(?<=[a-z0-9])(?=[A-Z])");

    private final ObjectMapper json;

    ProductResponseMapper(ObjectMapper json) {
        this.json = json;
    }

    ProductSummary summary(ProductSnapshot product) {
        return summary(product, Map.of());
    }

    private ProductSummary summary(ProductSnapshot product, Map<UUID, Map<String, Object>> demoEffective) {
        String saleStatus = product.saleAvailable() == null ? "UNKNOWN"
                : product.saleAvailable() ? "AVAILABLE" : "UNAVAILABLE";
        List<String> warnings = new ArrayList<>();
        if (product.saleAvailable() == null) {
            warnings.add("실제 판매 가능 여부 미확인");
        }
        if (!"ACTIVE".equals(product.status())) {
            warnings.add("비활성 상품");
        }
        if (product.options().isEmpty()) {
            warnings.add("등록된 가입 옵션 없음");
        } else if (product.options().stream().anyMatch(option -> "INACTIVE".equals(option.status()))) {
            warnings.add("비활성 가입 옵션 포함");
        }
        if (product.refundQuotes().stream().anyMatch(ProductSnapshot.RefundQuote::isDemo)) {
            warnings.add("시연용 환급금 포함. 실제 보험사 보증 금액과 구분됩니다.");
        }
        Object risk = product.terms().get("riskGrade");
        if (risk instanceof Long grade && (grade < 1 || grade > 6)) {
            throw new ProductDataException("Invalid fund risk grade");
        }
        return new ProductSummary(product.productId(), product.providerName() + ":" + product.productCode(),
                product.productCode(), product.productName(), product.providerName(), product.assetClass(),
                "ACTIVE".equals(product.status()), saleStatus, (Long) risk, product.termsAsOf(), product.catalogVersion(),
                product.options().stream().map(option -> option(option, demoEffective.get(option.optionId()))).toList(),
                List.copyOf(warnings),
                product.sourceVerified(), false);
    }

    ProductDetail detail(ProductSnapshot product, Map<UUID, Map<String, Object>> demoEffective) {
        Map<String, Object> terms = new LinkedHashMap<>(product.terms());
        INTERNAL_FUND_FIELDS.forEach(terms::remove);
        terms.put("eligibilityRule", product.eligibilityRule());
        Map<String, Object> provenance = new LinkedHashMap<>();
        Map<String, String> statuses = new LinkedHashMap<>();
        terms.forEach((key, value) -> {
            Map<String, Object> field = provenance(product.sourceAttributes(), key, value);
            provenance.put(key, field);
            statuses.put(key, (String) field.get("status"));
        });
        terms.replaceAll((key, value) -> displayValue(value));
        terms.computeIfPresent("preferredRateCondition", (key, value) -> conditionText(value));
        terms.computeIfPresent("eligibilityRule", (key, value) -> conditionText(value));
        if ("INSURANCE".equals(product.assetClass())) {
            terms.put("refundQuotes", product.refundQuotes().stream().map(this::quote).toList());
        }
        Map<String, Object> publicAttributes = new LinkedHashMap<>(provenance);
        publicAttributes.put("saleAvailable", provenance(product.sourceAttributes(), "saleAvailable",
                product.saleAvailable()));
        publicAttributes.put("termsAsOf", provenance(product.sourceAttributes(), "termsAsOf", product.termsAsOf()));
        publicAttributes.put("sourceUrl", provenance(product.sourceAttributes(), "sourceUrl", product.sourceUrl()));

        Map<String, Object> publicTerms = Collections.unmodifiableMap(terms);
        return new ProductDetail(summary(product, demoEffective), publicTerms, provenance, Map.of(), product.sourceUrl(),
                publicAttributes, statuses, publicTerms, product.sourceVerified());
    }

    private ProductOption option(ProductSnapshot.Option option, Map<String, Object> demoEffective) {
        Map<String, Object> rules = new LinkedHashMap<>(option.rules());
        rules.replaceAll((key, value) -> displayValue(value));
        rules.computeIfPresent("preferredRateCondition", (key, value) -> conditionText(value));

        Map<String, Object> metadata = new LinkedHashMap<>();
        addOptionMetadata(metadata, option, "paymentMode", option.paymentType());
        addOptionMetadata(metadata, option, "termMonths", option.termMonths());
        addOptionMetadata(metadata, option, "paymentTermMonths", option.paymentTermMonths());
        addOptionMetadata(metadata, option, "minMonthlyKrw", option.minMonthlyKrw());
        addOptionMetadata(metadata, option, "maxMonthlyKrw", option.maxMonthlyKrw());
        addOptionMetadata(metadata, option, "maxTotalKrw", option.maxTotalKrw());
        addOptionMetadata(metadata, option, "baseAnnualRate", option.baseAnnualRate());
        option.rules().forEach((key, value) -> addOptionMetadata(metadata, option, "rules." + key, value));

        return new ProductOption(option.optionCode(), option.paymentType(), option.termMonths(), option.minMonthlyKrw(),
                option.maxMonthlyKrw(), option.maxTotalKrw(), option.baseAnnualRate(), rules, metadata, demoEffective,
                "ACTIVE".equals(option.status()), option.paymentTermMonths());
    }

    private void addOptionMetadata(Map<String, Object> output, ProductSnapshot.Option option, String key, Object value) {
        output.put(key, provenance(option.fieldProvenance(), key, value));
    }

    private Map<String, Object> provenance(Map<String, Object> source, String key, Object value) {
        String field = key.startsWith("rules.") ? key.substring("rules.".length()) : key;
        Object metadata = source.get(key);
        if (metadata == null && key.startsWith("rules.") && source.get("rules") instanceof Map<?, ?> rules) {
            metadata = rules.get(field);
            if (metadata == null) {
                metadata = rules.get(snakeCase(field));
            }
        }
        if (metadata == null) {
            metadata = source.get(field);
        }
        if (metadata == null) {
            metadata = source.get(snakeCase(field));
        }
        if (metadata == null) {
            metadata = source.get(switch (field) {
                case "paymentMode" -> "payment_type";
                case "minMonthlyKrw" -> "min_monthly_amount";
                case "maxMonthlyKrw" -> "max_monthly_amount";
                case "maxTotalKrw" -> "max_total_amount";
                case "baseAnnualRate" -> "base_rate";
                case "return1y" -> "return_1y";
                case "return3y" -> "return_3y";
                case "return5y" -> "return_5y";
                default -> field;
            });
        }
        if (metadata == null && value instanceof Map<?, ?> fields && fields.containsKey("status")) {
            metadata = value;
        }

        Map<String, Object> result = new LinkedHashMap<>();
        Object status = metadata;
        if (metadata instanceof Map<?, ?> fields) {
            status = fields.get("status");
            fields.forEach((name, entry) -> {
                if (PROVENANCE_FIELDS.contains(name) && isScalar(entry)) {
                    result.put((String) name, entry);
                }
            });
        }
        String normalized = switch (status instanceof String text ? text : "") {
            case "KNOWN", "UNKNOWN", "NA", "UNLIMITED", "DEMO_ASSUMPTION" -> (String) status;
            case "N/A" -> "NA";
            default -> value == null || metadata != null ? "UNKNOWN" : "KNOWN";
        };
        result.put("status", normalized);
        return result;
    }

    private String snakeCase(String key) {
        return CAMEL_BOUNDARY.matcher(key).replaceAll("_").toLowerCase(java.util.Locale.ROOT);
    }

    private String conditionText(Object value) {
        if (value instanceof String text) {
            return text;
        }
        if (value instanceof Map<?, ?> fields && fields.get("raw") instanceof String raw) {
            return raw;
        }
        return json.writeValueAsString(value);
    }

    private Object displayValue(Object value) {
        if (value instanceof Map<?, ?> wrapper && wrapper.containsKey("raw")
                && wrapper.get("status") instanceof String status
                && Set.of("UNKNOWN", "NA", "N/A", "UNLIMITED", "DEMO_ASSUMPTION").contains(status)) {
            return null;
        }
        return value;
    }

    private InsuranceRefundQuote quote(ProductSnapshot.RefundQuote quote) {
        return new InsuranceRefundQuote(quote.quoteId(), quote.optionCode(), quote.quoteVersion(), quote.asOf(),
                quote.monthlyPremiumKrw(), quote.insuredAge(), quote.premiumTermMonths(), quote.contractTermMonths(),
                quote.contractStartDate(), quote.maturityDate(),
                quote.contractConditionSnapshot() instanceof Map<?, ?>
                        ? publicQuoteJson(quote.contractConditionSnapshot(), QUOTE_CONDITIONS) : Map.of(),
                publicQuoteJson(quote.premiumSchedule(), SCHEDULE_FIELDS), quote.conditionHash(), quote.sourceUrl(),
                quote.isDemo() ? "DEMO" : quote.dataMode(),
                quote.refundValues().stream().map(this::refundValue).toList());
    }

    private InsuranceRefundValue refundValue(ProductSnapshot.RefundValue value) {
        return new InsuranceRefundValue(value.elapsedMonths(), value.refundDate(), value.availableOn(),
                value.payoutType(), value.scenario(), value.payoutKey(), value.refundAmountKrw(), value.guaranteed(),
                value.appliedRate(), value.taxIncluded(), value.feeIncluded(), value.remainingTaxKrw(),
                value.remainingFeeKrw(), value.liquidityConditions());
    }

    private Object publicQuoteJson(Object value, Set<String> allowedFields) {
        if (value instanceof Map<?, ?> fields) {
            Map<String, Object> result = new LinkedHashMap<>();
            fields.forEach((name, entry) -> {
                if (allowedFields.contains(name)) {
                    result.put((String) name, publicQuoteJson(entry, allowedFields));
                }
            });
            return result;
        }
        if (value instanceof List<?> entries) {
            return entries.stream().map(entry -> publicQuoteJson(entry, allowedFields)).toList();
        }
        return isScalar(value) ? value : null;
    }

    private boolean isScalar(Object value) {
        return value instanceof String || value instanceof Boolean || value instanceof Number;
    }
}
