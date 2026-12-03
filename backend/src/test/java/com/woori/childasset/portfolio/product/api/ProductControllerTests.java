package com.woori.childasset.portfolio.product.api;

import com.woori.childasset.portfolio.product.api.dto.ProductPage;
import com.woori.childasset.portfolio.product.application.ProductDataException;
import com.woori.childasset.portfolio.product.application.ProductQueryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ProductController.class)
@AutoConfigureMockMvc(addFilters = false)
class ProductControllerTests {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ProductQueryService products;

    @Test
    void returnsDefaultPageInSuccessEnvelope() throws Exception {
        when(products.list(null, null, true, 0, 20)).thenReturn(new ProductPage(List.of(), 0, 20, 0));

        mvc.perform(get("/api/v1/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.totalElements").value(0));
    }

    @Test
    void acceptsInsuranceAndMonthlyFilters() throws Exception {
        when(products.list("INSURANCE", "MONTHLY", false, 1, 100))
                .thenReturn(new ProductPage(List.of(), 1, 100, 4));

        mvc.perform(get("/api/v1/products").param("assetClass", "INSURANCE").param("paymentMode", "MONTHLY")
                        .param("active", "false").param("page", "1").param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(4));
        verify(products).list("INSURANCE", "MONTHLY", false, 1, 100);
    }

    @Test
    void rejectsInvalidFiltersAndPaginationBeforeQuerying() throws Exception {
        mvc.perform(get("/api/v1/products").param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.field").value("size"));
        mvc.perform(get("/api/v1/products").param("page", "2147483647"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.field").value("page"));
        mvc.perform(get("/api/v1/products").param("active", ""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"));
        mvc.perform(get("/api/v1/products").param("assetClass", "INVALID"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.field").value("assetClass"));
        verifyNoInteractions(products);
    }

    @Test
    void distinguishesInvalidIdUnknownProductAndStorageFailure() throws Exception {
        UUID missing = UUID.fromString("00000000-0000-4000-8000-000000000001");
        when(products.findDetail(missing)).thenReturn(Optional.empty());
        when(products.list(null, null, true, 0, 20)).thenThrow(new DataAccessResourceFailureException("unavailable"));

        mvc.perform(get("/api/v1/products/1-1-1-1-1")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.field").value("productId"));
        mvc.perform(get("/api/v1/products/{id}", missing)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(get("/api/v1/products")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("UPSTREAM_UNAVAILABLE"));
    }

    @Test
    void reportsCatalogCorruptionAsAnError() throws Exception {
        when(products.list(null, null, true, 0, 20)).thenThrow(new ProductDataException("bad terms"));

        mvc.perform(get("/api/v1/products")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }
}
