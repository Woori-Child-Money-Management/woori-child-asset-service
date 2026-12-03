package com.woori.childasset.portfolio.product.api;

import com.woori.childasset.portfolio.product.api.dto.ProductDetail;
import com.woori.childasset.portfolio.product.api.dto.ProductPage;
import com.woori.childasset.portfolio.product.application.ProductQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/products")
public class ProductController {

    private static final Set<String> ASSET_CLASSES =
            Set.of("CASH", "SAVINGS", "BOND_FUND", "EQUITY_FUND", "INSURANCE");
    private static final Set<String> PAYMENT_MODES = Set.of("FIXED", "FLEXIBLE", "MONTHLY");

    private final ProductQueryService service;

    ProductController(ProductQueryService service) {
        this.service = service;
    }

    @GetMapping
    public Success<ProductPage> list(
            @RequestParam(name = "assetClass", required = false) String assetClass,
            @RequestParam(name = "paymentMode", required = false) String paymentMode,
            @RequestParam(name = "active", required = false) String active,
            @RequestParam(name = "page", required = false) String page,
            @RequestParam(name = "size", required = false) String size) {
        validateChoice("assetClass", assetClass, ASSET_CLASSES);
        validateChoice("paymentMode", paymentMode, PAYMENT_MODES);
        validateChoice("active", active, Set.of("true", "false"));
        long pageNumber = number("page", page, 0, 0, Integer.MAX_VALUE);
        int pageSize = (int) number("size", size, 20, 1, 100);
        if (pageNumber * pageSize > Integer.MAX_VALUE) {
            throw new ProductApiErrors.InvalidInput("page");
        }
        return new Success<>(service.list(assetClass, paymentMode, active == null || Boolean.parseBoolean(active),
                pageNumber, pageSize));
    }

    @GetMapping("/{productId}")
    public Success<ProductDetail> detail(@PathVariable("productId") String productId) {
        UUID id;
        try {
            id = UUID.fromString(productId);
            if (!id.toString().equalsIgnoreCase(productId)) {
                throw new IllegalArgumentException("Expected canonical UUID");
            }
        } catch (IllegalArgumentException e) {
            throw new ProductApiErrors.InvalidInput("productId");
        }
        return new Success<>(service.findDetail(id).orElseThrow(ProductApiErrors.NotFound::new));
    }

    private void validateChoice(String name, String value, Set<String> allowed) {
        if (value != null && !allowed.contains(value)) {
            throw new ProductApiErrors.InvalidInput(name);
        }
    }

    private long number(String name, String value, long fallback, long min, long max) {
        if (value == null) {
            return fallback;
        }
        try {
            long number = Long.parseLong(value);
            if (number >= min && number <= max && value.chars().allMatch(c -> c >= '0' && c <= '9')) {
                return number;
            }
        } catch (NumberFormatException ignored) {
            // Report overflow and malformed values through the same API contract.
        }
        throw new ProductApiErrors.InvalidInput(name);
    }

    public record Success<T>(T data) {
    }
}
