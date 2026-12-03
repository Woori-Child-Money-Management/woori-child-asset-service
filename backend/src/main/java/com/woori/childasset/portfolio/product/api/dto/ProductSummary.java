package com.woori.childasset.portfolio.product.api.dto;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record ProductSummary(
        UUID productId,
        String catalogKey,
        String productCode,
        String productName,
        String providerName,
        String assetClass,
        boolean active,
        String saleStatus,
        Long riskGrade,
        LocalDate termsAsOf,
        String catalogVersion,
        List<ProductOption> options,
        List<String> warnings,
        boolean sourceVerified,
        boolean demoSaleAvailable) {
}
