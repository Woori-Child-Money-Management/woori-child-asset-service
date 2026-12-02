package com.woori.childasset;

import com.woori.childasset.portfolio.product.api.dto.InsuranceRefundQuote;
import com.woori.childasset.portfolio.product.api.dto.ProductOption;
import com.woori.childasset.portfolio.product.api.dto.ProductSummary;
import com.woori.childasset.portfolio.product.application.ProductCatalogQuery;
import com.woori.childasset.portfolio.product.application.ProductDataException;
import com.woori.childasset.portfolio.product.application.ProductQueryService;
import com.woori.childasset.portfolio.product.application.ProductSnapshot;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = "spring.flyway.locations=classpath:db/migration,classpath:db/f01-test")
@Import(TestcontainersConfiguration.class)
@Tag("integration")
@Sql(scripts = "/db/f01-test/products.sql",
        executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class ProductCatalogIntegrationTests {

    private static final UUID SAVINGS_ID = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID INSURANCE_ID = UUID.fromString("10000000-0000-4000-8000-000000000002");
    private static final UUID CASH_ID = UUID.fromString("10000000-0000-4000-8000-000000000003");

    @Autowired
    private ProductQueryService products;

    @Autowired
    private ProductCatalogQuery catalog;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void pagesByProductAndReturnsOptionsOutsideThePaymentFilter() {
        var page = products.list("SAVINGS", "FIXED", true, 0, 1);
        assertThat(page.totalElements()).isEqualTo(1);
        assertThat(page.items()).extracting(ProductSummary::productId).containsExactly(SAVINGS_ID);
        assertThat(page.items().getFirst().options()).extracting(ProductOption::optionCode)
                .containsExactly("FIXED-12", "FIXED-24", "FLEXIBLE-12");
        var empty = products.list("SAVINGS", "FIXED", true, 2, 1);
        assertThat(empty.totalElements()).isEqualTo(1);
        assertThat(empty.items()).isEmpty();
    }

    @Test
    void readsFiveAssetClassesAndDistinguishesExplicitSourceStatuses() {
        assertThat(products.list(null, null, true, 0, 20).items()).extracting(ProductSummary::assetClass)
                .containsExactly("BOND_FUND", "CASH", "EQUITY_FUND", "INSURANCE", "SAVINGS");
        var detail = products.findDetail(CASH_ID).orElseThrow();
        assertThat(detail.summary().saleStatus()).isEqualTo("UNKNOWN");
        assertThat(detail.sourceAttributeStatus()).containsEntry("maxAmount", "UNLIMITED")
                .containsEntry("withdrawalRule", "NA").containsEntry("settlementDays", "UNKNOWN");
        assertThat(detail.terms()).containsEntry("minAmount", 0L).containsEntry("paymentChangeable", false);
    }

    @Test
    void exposesDemoDetailsButExcludesInactiveOptionsAndDemoQuotesFromActualLookup() {
        var detail = products.findDetail(INSURANCE_ID).orElseThrow();
        assertThat(detail.summary().options()).extracting(ProductOption::optionCode)
                .containsExactly("DEMO-ONLY", "REAL-MONTHLY");
        assertThat(detail.summary().options().getFirst().active()).isFalse();
        List<?> quotes = (List<?>) detail.terms().get("refundQuotes");
        assertThat(quotes).hasSize(3);
        var demo = (InsuranceRefundQuote) quotes.getFirst();
        assertThat(demo.dataMode()).isEqualTo("DEMO");
        assertThat(demo.refundValues().getFirst().refundAmountKrw()).isEqualTo(200L);

        var actual = catalog.findForActualRecommendation(INSURANCE_ID).orElseThrow();
        assertThat(actual.options()).extracting(ProductSnapshot.Option::optionCode).containsExactly("REAL-MONTHLY");
        assertThat(actual.refundQuotes()).extracting(ProductSnapshot.RefundQuote::quoteVersion)
                .containsExactly("ACTUAL-V1");
        assertThat(catalog.findForDemoReview(INSURANCE_ID).orElseThrow().refundQuotes()).hasSize(3);
    }

    @Test
    void reportsAnUnexpectedSecondDetailType() {
        String id = "10000000-0000-4000-8000-000000000007";
        jdbc.update("""
                INSERT INTO products(id, product_code, name, provider_name, category, status, asset_class, source_verified,
                                     catalog_version)
                VALUES (?, 'BROKEN', 'Broken', 'Fixture Bank', 'CASH', 'INACTIVE', 'CASH', false, 'V1')
                """, id);
        jdbc.update("INSERT INTO cash_terms(product_id) VALUES (?)", id);
        jdbc.update("INSERT INTO deposit_savings_terms(product_id) VALUES (?)", id);
        try {
            assertThatThrownBy(() -> products.findDetail(UUID.fromString(id)))
                    .isInstanceOf(ProductDataException.class);
        } finally {
            jdbc.update("DELETE FROM deposit_savings_terms WHERE product_id = ?", id);
            jdbc.update("DELETE FROM cash_terms WHERE product_id = ?", id);
            jdbc.update("DELETE FROM products WHERE id = ?", id);
        }
    }
}
