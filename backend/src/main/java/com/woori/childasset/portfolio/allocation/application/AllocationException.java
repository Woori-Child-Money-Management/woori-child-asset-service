package com.woori.childasset.portfolio.allocation.application;

public final class AllocationException extends RuntimeException {

    public enum Code {
        INVALID_INPUT, POLICY_UNAVAILABLE, INVALID_POLICY
    }

    private final Code code;

    AllocationException(Code code, String message) {
        super(message);
        this.code = code;
    }

    public Code code() {
        return code;
    }
}
