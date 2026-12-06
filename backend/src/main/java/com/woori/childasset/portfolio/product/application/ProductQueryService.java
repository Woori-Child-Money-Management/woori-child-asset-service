package com.woori.childasset.portfolio.product.application;

import com.woori.childasset.portfolio.product.api.dto.ProductDetail;
import com.woori.childasset.portfolio.product.api.dto.ProductPage;
import com.woori.childasset.portfolio.product.persistence.ProductCatalogRepository;
import com.woori.childasset.portfolio.product.persistence.entity.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class ProductQueryService implements ProductCatalogQuery {

    private final ProductCatalogRepository repository;
    private final CatalogSourceMapper source;
    private final ProductResponseMapper responses;
    private final ProductConditionResolver conditions;
    private final Environment environment;
    private final Clock clock;

    ProductQueryService(ProductCatalogRepository repository, CatalogSourceMapper source,
                        ProductResponseMapper responses, ProductConditionResolver conditions,
                        Environment environment, Clock clock) {
        this.repository = repository;
        this.source = source;
        this.responses = responses;
        this.conditions = conditions;
        this.environment = environment;
        this.clock = clock;
    }

    public ProductPage list(String assetClass, String paymentMode, boolean active, long page, int size) {
        int offset = Math.toIntExact(page * size);
        String status = active ? "ACTIVE" : "INACTIVE";
        List<String> ids = repository.findPageIds(status, assetClass, paymentMode, offset, size);
        long total = repository.count(status, assetClass, paymentMode);
        return new ProductPage(loadPage(ids, false, false).stream().map(responses::summary).toList(),
                page, size, total);
    }

    public Optional<ProductDetail> findDetail(UUID productId) {
        return find(productId, false).map(product -> responses.detail(product, demoPaymentLimits(product)));
    }

    private Map<UUID, Map<String, Object>> demoPaymentLimits(ProductSnapshot product) {
        if (!environment.matchesProfiles("local") || !"ACTIVE".equals(product.status())) {
            return Map.of();
        }
        LocalDate businessDate = LocalDate.now(clock.withZone(ZoneId.of("Asia/Seoul")));
        Map<UUID, Map<String, Object>> result = new HashMap<>();
        for (var option : product.options()) {
            if (!"ACTIVE".equals(option.status())) continue;
            var resolved = conditions.resolve(product, option, EffectiveProductConditions.Mode.DEMO, businessDate);
            var monthly = resolved.field("min_monthly_krw");
            var initial = resolved.field("min_initial_amount");
            Map<String, Object> limits = new LinkedHashMap<>();
            if (monthly.value() instanceof Number
                    || monthly.state() == EffectiveProductConditions.State.NOT_APPLICABLE) {
                var minimum = monthly;
                long monthlyAmount = monthly.value() instanceof Number value ? value.longValue() : 0;
                if (initial.value() instanceof Number value && value.longValue() > monthlyAmount
                        && (initial.state() == EffectiveProductConditions.State.KNOWN
                            || initial.state() == EffectiveProductConditions.State.DEMO_ASSUMPTION)) {
                    minimum = initial;
                }
                if (minimum.value() instanceof Number value && value.longValue() > 0) {
                    limits.put("minMonthlyKrw", value.longValue());
                    limits.put("minMonthlyAssumed", minimum.state() == EffectiveProductConditions.State.DEMO_ASSUMPTION);
                }
            }
            if (resolved.value("max_monthly_krw") instanceof Number maximum) {
                limits.put("maxMonthlyKrw", maximum.longValue());
            }
            if (resolved.value("max_total_krw") instanceof Number maximum) {
                limits.put("maxTotalKrw", maximum.longValue());
            }
            if (!limits.isEmpty()) {
                result.put(option.optionId(), Map.copyOf(limits));
            }
        }
        return result;
    }

    @Override
    public Optional<ProductSnapshot> findForActualRecommendation(UUID productId) {
        return find(productId, true);
    }

    @Override
    public Optional<ProductSnapshot> findForDemoReview(UUID productId) {
        return find(productId, false);
    }

    @Override
    public List<ProductSnapshot> findActualRecommendationPage(int offset, int size) {
        if (offset < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException("Invalid catalog batch bounds");
        }
        return loadPage(repository.findPageIds("ACTIVE", null, null, offset, size), true, true);
    }

    private Optional<ProductSnapshot> find(UUID productId, boolean actualOnly) {
        ProductEntity product = repository.findProduct(productId.toString());
        if (product == null || (actualOnly && !"ACTIVE".equals(product.getStatus()))) {
            return Optional.empty();
        }
        return Optional.of(load(List.of(product), true, actualOnly).getFirst());
    }

    private List<ProductSnapshot> loadPage(List<String> ids, boolean includeRefunds, boolean actualOnly) {
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<String, ProductEntity> byId = repository.findProducts(ids).stream()
                .collect(Collectors.toMap(ProductEntity::getId, Function.identity()));
        List<ProductEntity> ordered = new ArrayList<>();
        for (String id : ids) {
            ProductEntity product = byId.get(id);
            if (product == null) {
                throw new ProductDataException("Catalog page references a missing product");
            }
            ordered.add(product);
        }
        return load(ordered, includeRefunds, actualOnly);
    }

    private List<ProductSnapshot> load(List<ProductEntity> products, boolean includeRefunds, boolean actualOnly) {
        List<String> ids = products.stream().map(ProductEntity::getId).toList();
        Map<String, List<ProductOptionEntity>> optionsByProduct = repository.findOptions(ids).stream()
                .filter(option -> !actualOnly || "ACTIVE".equals(option.getStatus()))
                .collect(Collectors.groupingBy(ProductOptionEntity::getProductId));
        Map<String, Terms> termsByProduct = new HashMap<>();
        repository.findCashTerms(ids).forEach(row ->
                addTerms(termsByProduct, row.getProductId(), "CASH", source.terms(row)));
        repository.findSavingsTerms(ids).forEach(row ->
                addTerms(termsByProduct, row.getProductId(), "SAVINGS", source.terms(row)));
        repository.findFundTerms(ids).forEach(row ->
                addTerms(termsByProduct, row.getProductId(), "FUND", source.terms(row)));
        repository.findInsuranceTerms(ids).forEach(row ->
                addTerms(termsByProduct, row.getProductId(), "SAVINGS_INSURANCE", source.terms(row)));

        List<ProductOptionEntity> insuranceOptions = products.stream()
                .filter(product -> "SAVINGS_INSURANCE".equals(product.getCategory()))
                .flatMap(product -> optionsByProduct.getOrDefault(product.getId(), List.of()).stream())
                .toList();
        Map<String, List<ProductSnapshot.RefundQuote>> quotes = includeRefunds
                ? loadQuotes(insuranceOptions, actualOnly) : Map.of();

        return products.stream().map(product -> {
            List<ProductOptionEntity> options = optionsByProduct.getOrDefault(product.getId(), List.of());
            return snapshot(product, termsByProduct.get(product.getId()), options, quotes);
        }).toList();
    }

    private Map<String, List<ProductSnapshot.RefundQuote>> loadQuotes(
            List<ProductOptionEntity> options, boolean actualOnly) {
        List<InsuranceRefundQuoteEntity> quotes = repository.findRefundQuotes(
                        options.stream().map(ProductOptionEntity::getId).toList()).stream()
                .filter(quote -> !actualOnly || ("ACTUAL".equals(quote.getDataMode())
                        && quote.getQuoteVersion() != null && !quote.getQuoteVersion().startsWith("DEMO_")))
                .toList();
        Map<String, List<InsuranceRefundValueEntity>> values = repository.findRefundValues(
                        quotes.stream().map(InsuranceRefundQuoteEntity::getId).toList()).stream()
                .collect(Collectors.groupingBy(InsuranceRefundValueEntity::getQuoteId));
        Map<String, String> optionCodes = options.stream().collect(
                Collectors.toMap(ProductOptionEntity::getId, ProductOptionEntity::getOptionCode));

        Map<String, List<ProductSnapshot.RefundQuote>> byOption = new HashMap<>();
        for (InsuranceRefundQuoteEntity quote : quotes) {
            String optionId = quote.getProductOptionId();
            List<ProductSnapshot.RefundValue> refundValues = values.getOrDefault(quote.getId(), List.of())
                    .stream().map(source::refundValue).toList();
            byOption.computeIfAbsent(optionId, ignored -> new ArrayList<>())
                    .add(source.quote(quote, optionCodes.get(optionId), refundValues));
        }
        return byOption;
    }

    private ProductSnapshot snapshot(ProductEntity product, Terms terms, List<ProductOptionEntity> options,
                                     Map<String, List<ProductSnapshot.RefundQuote>> quotes) {
        String asset = CatalogSourceMapper.requiredEnum(product.getAssetClass(), "asset class",
                "CASH", "SAVINGS", "BOND_FUND", "EQUITY_FUND", "INSURANCE");
        String expectedCategory = switch (asset) {
            case "BOND_FUND", "EQUITY_FUND" -> "FUND";
            case "INSURANCE" -> "SAVINGS_INSURANCE";
            default -> asset;
        };
        if (terms == null || !expectedCategory.equals(terms.category())
                || !expectedCategory.equals(product.getCategory())) {
            throw new ProductDataException("Missing or incompatible product terms");
        }
        String status = CatalogSourceMapper.requiredEnum(product.getStatus(), "product status", "ACTIVE", "INACTIVE");
        if (product.getCatalogVersion() == null || product.getCatalogVersion().isBlank()) {
            throw new ProductDataException("Missing catalog version");
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("description", product.getDescription());
        if ("CASH".equals(asset) || "SAVINGS".equals(asset)) {
            detail.put("preferentialTerms", product.getPreferentialTerms());
        }
        detail.putAll(terms.fields());
        return new ProductSnapshot(CatalogSourceMapper.uuid(product.getId()), product.getProductCode(),
                product.getProviderName(), product.getName(), expectedCategory, asset, status,
                product.getSaleAvailable(), Boolean.TRUE.equals(product.getSourceVerified()), product.getTermsAsOf(),
                product.getSourceUrl(), product.getCatalogVersion(), source.json(product.getEligibilityRule()),
                source.object(product.getSourceAttributes()), Collections.unmodifiableMap(detail),
                options.stream().map(source::option).toList(),
                options.stream().flatMap(option -> quotes.getOrDefault(option.getId(), List.of()).stream()).toList());
    }

    private void addTerms(Map<String, Terms> terms, String id, String category, Map<String, Object> fields) {
        if (terms.putIfAbsent(id, new Terms(category, fields)) != null) {
            throw new ProductDataException("Product has terms in more than one table");
        }
    }

    private record Terms(String category, Map<String, Object> fields) {
    }
}
