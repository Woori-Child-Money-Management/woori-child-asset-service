package com.woori.childasset.portfolio.product.api.dto;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record InsuranceRefundQuote(
        UUID quoteId,
        String optionCode,
        String quoteVersion,
        LocalDate asOf,
        Long monthlyPremiumKrw,
        Long insuredAge,
        Long premiumTermMonths,
        Long contractTermMonths,
        LocalDate contractStartDate,
        LocalDate maturityDate,
        Object contractConditionSnapshot,
        Object premiumSchedule,
        String conditionHash,
        String sourceUrl,
        String dataMode,
        List<InsuranceRefundValue> refundValues) {
}
