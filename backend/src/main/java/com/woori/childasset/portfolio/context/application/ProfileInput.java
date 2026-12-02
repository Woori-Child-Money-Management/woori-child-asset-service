package com.woori.childasset.portfolio.context.application;

public record ProfileInput(InvestmentType investmentType, PreferenceType preferenceType,
                           Integer incomeStabilityScore, PreferenceAssessment preferenceAssessment) {

    public enum InvestmentType {
        CONSERVATIVE, MODERATE_CONSERVATIVE, BALANCED_RISK, GROWTH, AGGRESSIVE
    }

    public enum PreferenceType {
        STABILITY_FIRST, FLEXIBILITY_FIRST, RETURN_FIRST, LIQUIDITY_FIRST, BALANCED
    }

    public enum PreferenceAssessment {
        FINAL, BALANCED_UNKNOWN, INCOMPLETE
    }
}
