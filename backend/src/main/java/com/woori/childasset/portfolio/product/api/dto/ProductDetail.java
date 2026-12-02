package com.woori.childasset.portfolio.product.api.dto;

import java.util.Map;

public record ProductDetail(
        ProductSummary summary,
        Map<String, Object> terms,
        Map<String, Object> fieldProvenance,
        Map<String, Object> demoOverrides,
        String sourceUrl,
        Map<String, Object> sourceAttributes,
        Map<String, String> sourceAttributeStatus,
        Map<String, Object> effectiveTerms,
        boolean sourceVerified) {
}
