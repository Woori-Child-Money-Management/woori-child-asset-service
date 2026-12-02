package com.woori.childasset.portfolio.product.api.dto;

import java.math.BigDecimal;
import java.util.Map;

public record ProductOption(
        String optionCode,
        String paymentMode,
        Long termMonths,
        Long minMonthlyKrw,
        Long maxMonthlyKrw,
        Long maxTotalKrw,
        BigDecimal baseAnnualRate,
        Map<String, Object> rules,
        Map<String, Object> fieldProvenance,
        Map<String, Object> demoEffective,
        boolean active,
        Long paymentTermMonths) {
}
