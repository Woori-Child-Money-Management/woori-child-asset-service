package com.woori.childasset.portfolio.product.application;

import com.woori.childasset.portfolio.product.persistence.entity.*;
import org.springframework.stereotype.Component;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
class CatalogSourceMapper {

    private final ObjectReader jsonReader;

    CatalogSourceMapper(ObjectMapper objectMapper) {
        this.jsonReader = objectMapper.readerFor(Object.class)
                .with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    }

    ProductSnapshot.Option option(ProductOptionEntity row) {
        Map<String, Object> rules = new LinkedHashMap<>();
        rules.put("minInitialAmount", row.getMinInitialAmount());
        rules.put("minAdditionalAmount", row.getMinAdditionalAmount());
        rules.put("minTermMonths", asLong(row.getMinTermMonths()));
        rules.put("maxTermMonths", asLong(row.getMaxTermMonths()));
        rules.put("maxPreferredRate", row.getMaxPreferredRate());
        rules.put("preferredRateCondition", json(row.getPreferredRateCondition()));
        rules.put("paymentCycle", row.getPaymentCycle());
        rules.put("paymentChangeable", row.getPaymentChangeable());
        rules.put("paymentSuspendable", row.getPaymentSuspendable());
        rules.put("additionalPaymentAllowed", row.getAdditionalPaymentAllowed());
        rules.put("redemptionDays", asLong(row.getRedemptionDays()));
        rules.put("eligibilityRules", json(row.getEligibilityRules()));
        rules.put("paymentConditionRules", json(row.getPaymentConditionRules()));
        rules.put("optionConditionOverrides", json(row.getOptionConditionOverrides()));
        String status = requiredEnum(row.getStatus(), "option status", "ACTIVE", "INACTIVE");
        String paymentType = row.getPaymentType() == null ? null
                : requiredEnum(row.getPaymentType(), "payment type", "FIXED", "FLEXIBLE", "MONTHLY");

        return new ProductSnapshot.Option(uuid(row.getId()), row.getOptionCode(), status, paymentType,
                asLong(row.getTermMonths()), asLong(row.getPaymentTermMonths()), row.getMinMonthlyKrw(),
                row.getMaxMonthlyKrw(), row.getMaxTotalKrw(), row.getBaseAnnualRate(),
                Collections.unmodifiableMap(rules), object(row.getFieldProvenance()), json(row.getReturnScenarioRules()));
    }

    ProductSnapshot.RefundQuote quote(InsuranceRefundQuoteEntity row, String optionCode,
                                      List<ProductSnapshot.RefundValue> values) {
        if (row.getMonthlyPremiumKrw() == null || row.getAsOf() == null || row.getQuoteVersion() == null
                || row.getConditionHash() == null || row.getDataMode() == null || row.getDataMode().isBlank()) {
            throw new ProductDataException("Incomplete insurance refund quote");
        }
        return new ProductSnapshot.RefundQuote(uuid(row.getId()), uuid(row.getProductOptionId()), optionCode,
                row.getQuoteVersion(), row.getAsOf(), row.getMonthlyPremiumKrw(), asLong(row.getInsuredAge()),
                asLong(row.getPremiumTermMonths()), asLong(row.getContractTermMonths()),
                row.getContractStartDate(), row.getMaturityDate(), json(row.getContractConditionSnapshot()),
                json(row.getPremiumSchedule()), row.getConditionHash(), row.getSourceUrl(), row.getDataMode(), values);
    }

    ProductSnapshot.RefundValue refundValue(InsuranceRefundValueEntity row) {
        if (row.getRefundAmountKrw() == null || row.getPayoutKey() == null || row.getAvailableOn() == null
                || row.getRefundDate() == null || row.getGuaranteed() == null || row.getTaxIncluded() == null
                || row.getFeeIncluded() == null) {
            throw new ProductDataException("Incomplete insurance refund value");
        }
        String payoutType = requiredEnum(row.getPayoutType(), "payout type", "MATURITY", "SURRENDER");
        String scenario = requiredEnum(row.getScenario(), "scenario", "PESSIMISTIC", "BASE", "OPTIMISTIC");
        return new ProductSnapshot.RefundValue(asLong(row.getElapsedMonths()), row.getRefundDate(),
                row.getAvailableOn(), payoutType, scenario, row.getPayoutKey(), row.getRefundAmountKrw(),
                row.getGuaranteed(), row.getAppliedRate(), row.getTaxIncluded(), row.getFeeIncluded(),
                row.getRemainingTaxKrw(), row.getRemainingFeeKrw(), json(row.getLiquidityConditions()));
    }

    Map<String, Object> terms(CashTermsEntity row) {
        Map<String, Object> terms = new LinkedHashMap<>();
        terms.put("minAmount", row.getMinAmount());
        terms.put("maxAmount", row.getMaxAmount());
        terms.put("principalGuaranteed", row.getPrincipalGuaranteed());
        terms.put("depositProtected", row.getDepositProtected());
        terms.put("depositProtectionRule", json(row.getDepositProtectionRule()));
        terms.put("baseRate", row.getBaseRate());
        terms.put("maxPreferredRate", row.getMaxPreferredRate());
        terms.put("preferredRateCondition", json(row.getPreferredRateCondition()));
        terms.put("balanceRateTiers", json(row.getBalanceRateTiers()));
        terms.put("interestPaymentCycle", row.getInterestPaymentCycle());
        terms.put("interestCalculationType", row.getInterestCalculationType());
        terms.put("taxRule", json(row.getTaxRule()));
        terms.put("paymentChangeable", row.getPaymentChangeable());
        terms.put("paymentSuspendable", row.getPaymentSuspendable());
        terms.put("additionalPaymentAllowed", row.getAdditionalPaymentAllowed());
        terms.put("partialWithdrawalAllowed", row.getPartialWithdrawalAllowed());
        terms.put("fullWithdrawalAllowed", row.getFullWithdrawalAllowed());
        terms.put("settlementDays", asLong(row.getSettlementDays()));
        terms.put("withdrawalRule", json(row.getWithdrawalRule()));
        return terms;
    }

    Map<String, Object> terms(DepositSavingsTermsEntity row) {
        Map<String, Object> terms = new LinkedHashMap<>();
        terms.put("principalGuaranteed", row.getPrincipalGuaranteed());
        terms.put("depositProtected", row.getDepositProtected());
        terms.put("depositProtectionRule", json(row.getDepositProtectionRule()));
        terms.put("interestCalculationType", row.getInterestCalculationType());
        terms.put("interestPaymentType", row.getInterestPaymentType());
        terms.put("taxRule", json(row.getTaxRule()));
        terms.put("partialWithdrawalAllowed", row.getPartialWithdrawalAllowed());
        terms.put("earlyTerminationAllowed", row.getEarlyTerminationAllowed());
        terms.put("earlyTerminationRateRule", json(row.getEarlyTerminationRateRule()));
        terms.put("settlementDays", asLong(row.getSettlementDays()));
        return terms;
    }

    Map<String, Object> terms(FundTermsEntity row) {
        Map<String, Object> terms = new LinkedHashMap<>();
        terms.put("fundCode", row.getFundCode());
        terms.put("fundType", row.getFundType());
        terms.put("fundClass", row.getFundClass());
        terms.put("assetManager", row.getAssetManager());
        terms.put("inceptionDate", row.getInceptionDate());
        terms.put("riskGrade", asLong(row.getRiskGrade()));
        terms.put("installmentAvailable", row.getInstallmentAvailable());
        terms.put("return1y", row.getReturn1y());
        terms.put("return3y", row.getReturn3y());
        terms.put("return5y", row.getReturn5y());
        terms.put("returnAsOf", row.getReturnAsOf());
        terms.put("annualManagementFee", row.getAnnualManagementFee());
        terms.put("totalExpenseRatio", row.getTotalExpenseRatio());
        terms.put("syntheticExpenseRatio", row.getSyntheticExpenseRatio());
        terms.put("frontEndFee", row.getFrontEndFee());
        terms.put("backEndFee", row.getBackEndFee());
        terms.put("redemptionFeeRule", json(row.getRedemptionFeeRule()));
        terms.put("taxRule", json(row.getTaxRule()));
        terms.put("partialRedemptionAllowed", row.getPartialRedemptionAllowed());
        terms.put("fullRedemptionAllowed", row.getFullRedemptionAllowed());
        terms.put("settlementDays", asLong(row.getSettlementDays()));
        terms.put("settlementDaysAfterCutoff", asLong(row.getSettlementDaysAfterCutoff()));
        terms.put("redemptionRestriction", json(row.getRedemptionRestriction()));
        terms.put("historicalReturns", json(row.getHistoricalReturns()));
        terms.put("fundAttributes", json(row.getFundAttributes()));
        terms.put("returnAssumptions", json(row.getReturnAssumptions()));
        return terms;
    }

    Map<String, Object> terms(InsuranceTermsEntity row) {
        Map<String, Object> terms = new LinkedHashMap<>();
        terms.put("insuranceType", row.getInsuranceType());
        terms.put("currencyCode", row.getCurrencyCode());
        terms.put("isVariable", row.getIsVariable());
        terms.put("payoutType", row.getPayoutType());
        terms.put("eligibleAgeRange", json(row.getEligibleAgeRange()));
        terms.put("contractEligibilityRule", json(row.getContractEligibilityRule()));
        terms.put("salesChannel", row.getSalesChannel());
        terms.put("maturityPayoutRule", json(row.getMaturityPayoutRule()));
        terms.put("depositProtected", row.getDepositProtected());
        terms.put("depositProtectionRule", json(row.getDepositProtectionRule()));
        terms.put("minimumGuaranteedRate", row.getMinimumGuaranteedRate());
        terms.put("averageDeclaredRate", row.getAverageDeclaredRate());
        terms.put("declaredRate", row.getDeclaredRate());
        terms.put("rateAsOf", row.getRateAsOf());
        terms.put("expenseRule", json(row.getExpenseRule()));
        terms.put("taxRule", json(row.getTaxRule()));
        terms.put("partialWithdrawalAllowed", row.getPartialWithdrawalAllowed());
        terms.put("earlyTerminationAllowed", row.getEarlyTerminationAllowed());
        terms.put("settlementDays", asLong(row.getSettlementDays()));
        terms.put("withdrawalPenalty", json(row.getWithdrawalPenalty()));
        return terms;
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> object(String value) {
        return switch (json(value)) {
            case null -> Map.of();
            case Map<?, ?> map -> (Map<String, Object>) map;
            default -> throw new ProductDataException("Expected a JSON object in catalog metadata");
        };
    }

    Object json(String value) {
        if (value == null) {
            return null;
        }
        try {
            return freeze(jsonReader.readValue(value));
        } catch (tools.jackson.core.JacksonException e) {
            throw new ProductDataException("Invalid catalog JSON", e);
        }
    }

    private Object freeze(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> frozen = new LinkedHashMap<>();
            map.forEach((key, child) -> frozen.put((String) key, freeze(child)));
            return Collections.unmodifiableMap(frozen);
        }
        if (value instanceof List<?> list) {
            return list.stream().map(this::freeze).toList();
        }
        return value;
    }

    static UUID uuid(String id) {
        try {
            if (id == null || id.length() != 36) {
                throw new IllegalArgumentException("Expected a 36-character UUID");
            }
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            throw new ProductDataException("Invalid catalog UUID");
        }
    }

    static Long asLong(Number value) {
        return value == null ? null : value.longValue();
    }

    static String requiredEnum(String value, String field, String... allowed) {
        for (String member : allowed) {
            if (member.equals(value)) {
                return value;
            }
        }
        throw new ProductDataException("Invalid catalog " + field);
    }
}
