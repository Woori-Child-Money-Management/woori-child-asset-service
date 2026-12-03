package com.woori.childasset.portfolio.recommendation.application;

public final class RecommendationException extends RuntimeException {
    public enum Code { FORBIDDEN, NOT_FOUND, DATA_CONFLICT, STALE_CONTEXT, UPSTREAM_UNAVAILABLE }

    private final Code code;

    public RecommendationException(Code code) {
        super(code.name());
        this.code = code;
    }

    public Code code() {
        return code;
    }
}
