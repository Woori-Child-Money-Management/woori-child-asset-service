package com.woori.childasset.portfolio.product.application;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProductCatalogQuery {

    /** Active catalog data for actual recommendations. Sale status remains an input to F04. */
    Optional<ProductSnapshot> findForActualRecommendation(UUID productId);

    List<ProductSnapshot> findActualRecommendationPage(int offset, int size);

    /** Source data for an explicitly requested DEMO workflow, without applying assumptions. */
    Optional<ProductSnapshot> findForDemoReview(UUID productId);
}
