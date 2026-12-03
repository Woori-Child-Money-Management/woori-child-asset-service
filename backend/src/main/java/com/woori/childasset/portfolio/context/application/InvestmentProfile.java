package com.woori.childasset.portfolio.context.application;

import java.time.Instant;
import java.util.UUID;

public record InvestmentProfile(UUID riskPreferenceId, int profileVersion,
                                ProfileInput.InvestmentType investmentType,
                                ProfileInput.PreferenceType preferenceType,
                                Integer incomeStabilityScore,
                                ProfileInput.PreferenceAssessment preferenceAssessment,
                                Instant updatedAt) {
}
