package com.woori.childasset.portfolio.product.application;

import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.config.YamlMapFactoryBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
public class DemoProductPolicies {
    static final String OPTIONS = "DEMO_PRODUCT_OPTIONS_V1";
    static final String ELIGIBILITY = "DEMO_ELIGIBILITY_V1";
    static final String INSURANCE = "DEMO_INSURANCE_CONDITIONS_V1";
    static final String FUND = "DEMO_FUND_RETURNS_V1";

    private final Map<String, Object> policies;

    public DemoProductPolicies() {
        var yaml = new YamlMapFactoryBean();
        yaml.setResources(new ClassPathResource("portfolio/demo-product-policies.yml"));
        policies = Map.copyOf(yaml.getObject());
    }

    DemoProductPolicies(Map<String, Object> policies) {
        this.policies = Map.copyOf(policies);
    }

    Map<?, ?> policy(String name) {
        return map(policies.get(name));
    }

    boolean designated(String productCode) {
        return policy(ELIGIBILITY).get("productCodes") instanceof List<?> codes && codes.contains(productCode);
    }

    Map<?, ?> approvedOption(ProductSnapshot product, ProductSnapshot.Option option) {
        var options = map(map(policy(OPTIONS).get("approvedOptionConditions")).get(product.productCode()));
        var configured = map(options.get(option.optionCode()));
        return option.optionId().toString().equals(configured.get("optionId")) ? configured : Map.of();
    }

    public boolean permitsFixture(ProductSnapshot product, ProductSnapshot.RefundQuote quote) {
        return "INSURANCE".equals(product.assetClass()) && designated(product.productCode())
                && "DEMO".equals(quote.dataMode()) && Boolean.TRUE.equals(map(quote.contractConditionSnapshot()).get("fixtureOnly"))
                && (("DEMO_TEST_V1".equals(quote.quoteVersion())
                        && quote.quoteVersion().equals(map(policy(INSURANCE).get("approvedQuoteOptions"))
                                .get(quote.optionId().toString())))
                    || ("DEMO_DAILY_V1".equals(quote.quoteVersion())
                        && policy(INSURANCE).get("dailyQuoteOptions") instanceof List<?> options
                        && options.contains(quote.optionId().toString())));
    }

    static Map<?, ?> map(Object value) {
        return value instanceof Map<?, ?> map ? map : Map.of();
    }
}
