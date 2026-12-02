package com.woori.childasset.portfolio.context.application;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

public record RecommendationContext(UUID userId, UUID familyId, UUID confirmedAnalysisId,
                                    Target target, LocalDate businessDate, InvestmentProfile profile,
                                    UUID policyVersionId, String policyVersionCode,
                                    CatalogReference catalog, HouseholdBudget householdBudget,
                                    BudgetComparison budgetComparison, InsuranceInput insurance,
                                    List<InsuranceInputIssue> insuranceInputIssues, ApplicantFacts applicantFacts) {

    public record Target(UUID familyId, UUID draftKey, UUID goalId, LocalDate targetDate,
                         int remainingMonths, long targetAmountKrw, long monthlyBudgetKrw) {
    }

    public record CatalogReference(String version, LocalDate asOf) {
    }

    public record HouseholdBudget(Long availableKrw, YearMonth month, BudgetBasis basis, String sourceVersion,
                                  Long otherConfirmedPaymentsKrw, Long unrepresentedObligationsKrw) {
    }

    public enum BudgetBasis {
        BEFORE_SERVICE_PAYMENTS, AFTER_SERVICE_PAYMENTS, UNKNOWN
    }

    public enum BudgetComparison {
        WITHIN_AVAILABLE, EXCEEDS_AVAILABLE, UNAVAILABLE
    }

    public record InsuranceInput(Boolean insuranceOptIn, Boolean insuranceRiskAcknowledged,
                                 Instant acknowledgedAt, String noticeVersion) {
    }

    public enum InsuranceInputIssue {
        OPT_IN_NOT_CONFIRMED, RISK_NOT_ACKNOWLEDGED, INCOME_STABILITY_UNKNOWN,
        INCOME_STABILITY_BELOW_MINIMUM, HOUSEHOLD_BUDGET_UNAVAILABLE, HOUSEHOLD_COMMITMENTS_UNKNOWN
    }

    public record ApplicantFacts(LocalDate birthDate, List<String> verifiedHeldProductCodes) {

        public ApplicantFacts {
            verifiedHeldProductCodes = verifiedHeldProductCodes == null
                    ? null : List.copyOf(verifiedHeldProductCodes);
        }
    }
}
