package com.woori.childasset.portfolio.context.application;

public final class ContextException extends RuntimeException {

    public enum Code {
        INVALID_INPUT, UNAUTHENTICATED, FORBIDDEN, PROFILE_INCOMPLETE,
        UPSTREAM_UNAVAILABLE, DATA_CONFLICT
    }

    private final Code code;
    private final String field;

    ContextException(Code code, String field) {
        super(code.name());
        this.code = code;
        this.field = field;
    }

    public Code code() {
        return code;
    }

    public String field() {
        return field;
    }

    public static ContextException invalid(String field) {
        return new ContextException(Code.INVALID_INPUT, field);
    }

    public static ContextException unauthenticated() {
        return new ContextException(Code.UNAUTHENTICATED, null);
    }
}
