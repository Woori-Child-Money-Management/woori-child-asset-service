package com.woori.childasset.portfolio.product.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import org.jspecify.annotations.Nullable;

public record EffectiveProductConditions(Map<String, Condition> fields, @Nullable FundReturns fundReturns,
                                         Map<String, AppliedAssumption> assumptions) {
    public EffectiveProductConditions {
        fields = Map.copyOf(fields);
        assumptions = Map.copyOf(assumptions);
    }

    public Condition field(String name) {
        return fields.getOrDefault(name, new Condition(State.UNKNOWN, null));
    }

    public @Nullable Object value(String name) {
        return field(name).value();
    }

    public enum Mode { STRICT, DEMO }

    public enum State { KNOWN, UNKNOWN, NOT_APPLICABLE, UNLIMITED, DEMO_ASSUMPTION }

    public record Condition(State state, @Nullable Object value) {}

    public record AppliedAssumption(String policyVersion, Object value) {}

    public record FundReturns(BigDecimal pessimistic, BigDecimal base, BigDecimal optimistic, LocalDate asOf,
                              String source, String policyVersion, String dataMode, String returnBasis,
                              boolean feeIncluded, boolean taxIncluded) {}
}
