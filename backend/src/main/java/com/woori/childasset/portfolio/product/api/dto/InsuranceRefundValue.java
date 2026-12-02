package com.woori.childasset.portfolio.product.api.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

public record InsuranceRefundValue(
        Long elapsedMonths,
        LocalDate refundDate,
        LocalDate availableOn,
        String payoutType,
        String scenario,
        String payoutKey,
        Long refundAmountKrw,
        Boolean guaranteed,
        BigDecimal appliedRate,
        Boolean taxIncluded,
        Boolean feeIncluded,
        Long remainingTaxKrw,
        Long remainingFeeKrw,
        Object liquidityConditions) {
}
