package com.woori.childasset.portfolio.product.api.dto;

import java.util.List;

public record ProductPage(
        List<ProductSummary> items,
        long page,
        long size,
        long totalElements) {
}
