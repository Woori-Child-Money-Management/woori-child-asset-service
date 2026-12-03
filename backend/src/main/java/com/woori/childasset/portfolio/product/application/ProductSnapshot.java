package com.woori.childasset.portfolio.product.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record ProductSnapshot(UUID productId, String productCode, String providerName, String productName,
                              String category, String assetClass, String status, Boolean saleAvailable,
                              boolean sourceVerified, LocalDate termsAsOf, String sourceUrl, String catalogVersion,
                              Object eligibilityRule, Map<String, Object> sourceAttributes, Map<String, Object> terms,
                              List<Option> options, List<RefundQuote> refundQuotes) {

    public record Option(UUID optionId, String optionCode, String status, String paymentType, Long termMonths,
                         Long paymentTermMonths, Long minMonthlyKrw, Long maxMonthlyKrw, Long maxTotalKrw,
                         BigDecimal baseAnnualRate, Map<String, Object> rules, Map<String, Object> fieldProvenance,
                         Object returnScenarioRules) {
    }

    public record RefundQuote(UUID quoteId, UUID optionId, String optionCode, String quoteVersion, LocalDate asOf,
                              Long monthlyPremiumKrw, Long insuredAge, Long premiumTermMonths,
                              Long contractTermMonths, LocalDate contractStartDate, LocalDate maturityDate,
                              Object contractConditionSnapshot, Object premiumSchedule, String conditionHash,
                              String sourceUrl, String dataMode, List<RefundValue> refundValues) {

        public boolean isDemo() {
            return "DEMO".equals(dataMode) || quoteVersion.startsWith("DEMO_");
        }
    }

    public record RefundValue(Long elapsedMonths, LocalDate refundDate, LocalDate availableOn, String payoutType,
                              String scenario, String payoutKey, Long refundAmountKrw, Boolean guaranteed,
                              BigDecimal appliedRate, Boolean taxIncluded, Boolean feeIncluded, Long remainingTaxKrw,
                              Long remainingFeeKrw, Object liquidityConditions) {
    }
}
