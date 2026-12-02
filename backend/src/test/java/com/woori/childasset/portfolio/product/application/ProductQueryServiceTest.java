package com.woori.childasset.portfolio.product.application;

import com.woori.childasset.portfolio.product.api.dto.InsuranceRefundQuote;
import com.woori.childasset.portfolio.product.persistence.ProductCatalogRepository;
import com.woori.childasset.portfolio.product.persistence.entity.InsuranceRefundQuoteEntity;
import com.woori.childasset.portfolio.product.persistence.entity.InsuranceTermsEntity;
import com.woori.childasset.portfolio.product.persistence.entity.ProductEntity;
import com.woori.childasset.portfolio.product.persistence.entity.ProductOptionEntity;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ProductQueryServiceTest {

    private static final UUID PRODUCT = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final String ACTIVE_OPTION = "20000000-0000-4000-8000-000000000001";
    private static final String INACTIVE_OPTION = "20000000-0000-4000-8000-000000000002";
    private static final String ACTUAL_QUOTE = "30000000-0000-4000-8000-000000000001";
    private static final String DEMO_QUOTE = "30000000-0000-4000-8000-000000000002";
    private static final String UNKNOWN_QUOTE = "30000000-0000-4000-8000-000000000003";
    private static final String INACTIVE_QUOTE = "30000000-0000-4000-8000-000000000004";

    private final ProductCatalogRepository repository = mock(ProductCatalogRepository.class);
    private final JsonMapper json = JsonMapper.builder().build();
    private final ProductQueryService service = new ProductQueryService(repository,
            new CatalogSourceMapper(json), new ProductResponseMapper(json));

    @Test
    void separatesDisplayDataAndActualRecommendationData() {
        ProductEntity product = mock(ProductEntity.class);
        when(product.getId()).thenReturn(PRODUCT.toString());
        when(product.getAssetClass()).thenReturn("INSURANCE");
        when(product.getCategory()).thenReturn("SAVINGS_INSURANCE");
        when(product.getCatalogVersion()).thenReturn("V1");
        when(product.getStatus()).thenReturn("ACTIVE");
        when(product.getSaleAvailable()).thenReturn(null);
        when(product.getSourceVerified()).thenReturn(false);
        when(product.getSourceAttributes()).thenReturn("""
                {"deposit_protected":{"status":"N/A"},"unknown_private_field":{"raw":"private"}}
                """);

        InsuranceTermsEntity terms = mock(InsuranceTermsEntity.class);
        when(terms.getProductId()).thenReturn(PRODUCT.toString());
        when(terms.getIsVariable()).thenReturn(false);
        when(repository.findProduct(PRODUCT.toString())).thenReturn(product);
        when(repository.findInsuranceTerms(List.of(PRODUCT.toString()))).thenReturn(List.of(terms));
        var activeOption = option(ACTIVE_OPTION, "ACTIVE");
        var inactiveOption = option(INACTIVE_OPTION, "INACTIVE");
        when(repository.findOptions(List.of(PRODUCT.toString()))).thenReturn(List.of(activeOption, inactiveOption));

        var actual = quote(ACTUAL_QUOTE, ACTIVE_OPTION, "ACTUAL-V1", "ACTUAL");
        var demo = quote(DEMO_QUOTE, ACTIVE_OPTION, "DEMO_TEST_V1", "DEMO");
        var unknown = quote(UNKNOWN_QUOTE, ACTIVE_OPTION, "OTHER-V1", "UNKNOWN");
        var inactive = quote(INACTIVE_QUOTE, INACTIVE_OPTION, "ACTUAL-V2", "ACTUAL");
        when(repository.findRefundQuotes(List.of(ACTIVE_OPTION)))
                .thenReturn(List.of(actual, demo, unknown));
        when(repository.findRefundQuotes(List.of(ACTIVE_OPTION, INACTIVE_OPTION)))
                .thenReturn(List.of(actual, demo, unknown, inactive));

        var display = service.findDetail(PRODUCT).orElseThrow();
        assertThat(display.summary().saleStatus()).isEqualTo("UNKNOWN");
        assertThat(display.summary().options().getLast().active()).isFalse();
        assertThat(display.terms()).containsEntry("isVariable", false);
        assertThat(display.sourceAttributeStatus()).containsEntry("depositProtected", "NA");
        assertThat(display.sourceAttributes()).doesNotContainKey("unknown_private_field");
        List<?> quotes = (List<?>) display.terms().get("refundQuotes");
        var demoDisplay = (InsuranceRefundQuote) quotes.get(1);
        assertThat(demoDisplay.dataMode()).isEqualTo("DEMO");
        assertThat(demoDisplay.contractConditionSnapshot()).isEqualTo(java.util.Map.of("insured_age", 8));

        var recommendationData = service.findForActualRecommendation(PRODUCT).orElseThrow();
        assertThat(recommendationData.options()).extracting(ProductSnapshot.Option::optionId)
                .containsExactly(UUID.fromString(ACTIVE_OPTION));
        assertThat(recommendationData.refundQuotes()).extracting(ProductSnapshot.RefundQuote::quoteId)
                .containsExactly(UUID.fromString(ACTUAL_QUOTE));
    }

    private ProductOptionEntity option(String id, String status) {
        ProductOptionEntity row = mock(ProductOptionEntity.class);
        when(row.getId()).thenReturn(id);
        when(row.getProductId()).thenReturn(PRODUCT.toString());
        when(row.getStatus()).thenReturn(status);
        when(row.getOptionCode()).thenReturn(status);
        return row;
    }

    private InsuranceRefundQuoteEntity quote(String id, String option, String version, String mode) {
        InsuranceRefundQuoteEntity row = mock(InsuranceRefundQuoteEntity.class);
        when(row.getId()).thenReturn(id);
        when(row.getProductOptionId()).thenReturn(option);
        when(row.getQuoteVersion()).thenReturn(version);
        when(row.getDataMode()).thenReturn(mode);
        when(row.getMonthlyPremiumKrw()).thenReturn(1_000L);
        when(row.getAsOf()).thenReturn(LocalDate.of(2026, 1, 1));
        when(row.getConditionHash()).thenReturn("a".repeat(64));
        when(row.getContractConditionSnapshot()).thenReturn("""
                {"insured_age":8,"name":"Fixture only"}
                """);
        return row;
    }
}
