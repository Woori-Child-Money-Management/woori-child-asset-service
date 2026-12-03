package com.woori.childasset.householdfinance.dashboard;

final class DashboardFailure extends RuntimeException {
    private final Code code;

    DashboardFailure(Code code) {
        super(code.name());
        this.code = code;
    }

    Code code() {
        return code;
    }

    enum Code { INVALID_INPUT, UNAUTHENTICATED, FORBIDDEN, NOT_FOUND, NO_ACCESSIBLE_CONFIRMED, STALE_CONTEXT, DATA_CONFLICT }
}
