package com.woori.childasset.portfolio.recommendation.application;

import java.util.Map;

public final class RecommendationException extends RuntimeException {
    public enum Code {
        FORBIDDEN, NOT_FOUND, DATA_CONFLICT, STALE_CONTEXT, BUDGET_EXCEEDED, UPSTREAM_UNAVAILABLE,
        PLAN_NOT_CONFIRMABLE, APPROVAL_EXPIRED, IDEMPOTENCY_CONFLICT, REVISION_CONFLICT
    }

    private final Code code;
    private final Map<String, Long> details;

    public RecommendationException(Code code) {
        this(code, Map.of());
    }

    private RecommendationException(Code code, Map<String, Long> details) {
        super(code.name());
        this.code = code;
        this.details = details;
    }

    public Code code() {
        return code;
    }

    public Map<String, Long> details() {
        return details;
    }

    public static RecommendationException budgetExceeded(long remainingKrw) {
        return new RecommendationException(Code.BUDGET_EXCEEDED, Map.of("remainingKrw", remainingKrw));
    }
}
