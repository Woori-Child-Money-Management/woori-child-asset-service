package com.woori.childasset.portfolio.context.application;

import com.woori.childasset.portfolio.context.application.RecommendationContext.ApplicantFacts;
import com.woori.childasset.portfolio.context.application.RecommendationContext.BudgetComparison;
import com.woori.childasset.portfolio.context.application.RecommendationContext.CatalogReference;
import com.woori.childasset.portfolio.context.application.RecommendationContext.HouseholdBudget;
import com.woori.childasset.portfolio.context.application.RecommendationContext.InsuranceInput;
import com.woori.childasset.portfolio.context.application.RecommendationContext.InsuranceInputIssue;
import com.woori.childasset.portfolio.context.application.RecommendationContext.Target;
import com.woori.childasset.portfolio.context.persistence.RecommendationPolicyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.woori.childasset.portfolio.context.application.ContextException.Code.DATA_CONFLICT;
import static com.woori.childasset.portfolio.context.application.ContextException.Code.FORBIDDEN;
import static com.woori.childasset.portfolio.context.application.ContextException.Code.PROFILE_INCOMPLETE;
import static com.woori.childasset.portfolio.context.application.ContextException.Code.UPSTREAM_UNAVAILABLE;
import static com.woori.childasset.portfolio.context.application.RecommendationContext.BudgetBasis.BEFORE_SERVICE_PAYMENTS;

@Service
public class RecommendationContextService {

    private final InvestmentProfileService profiles;
    private final RecommendationPolicyRepository policies;

    public RecommendationContextService(InvestmentProfileService profiles, RecommendationPolicyRepository policies) {
        this.profiles = profiles;
        this.policies = policies;
    }

    /**
     * F08 supplies server-trusted BE1/BE2 results and the selected policy and F01 catalog snapshot.
     * These records are an internal contract and are never bound directly from an HTTP request.
     */
    @Transactional(readOnly = true)
    public RecommendationContext create(UUID userId, Inputs inputs) {
        if (userId == null) {
            throw ContextException.unauthenticated();
        }
        if (inputs == null) {
            throw ContextException.invalid("recommendationContext");
        }
        FamilyAccess access = inputs.access();
        if (access == null) {
            throw new ContextException(UPSTREAM_UNAVAILABLE, "familyAccess");
        }
        if (!userId.equals(access.userId()) || access.familyId() == null || !access.activeMember()
                || !access.validConsent() || !access.sharingAllowed()) {
            throw new ContextException(FORBIDDEN, "familyAccess");
        }
        ConfirmedAnalysis analysis = inputs.analysis();
        if (analysis == null || analysis.id() == null || !analysis.confirmed()) {
            throw new ContextException(DATA_CONFLICT, "confirmedAnalysis");
        }
        if (!access.familyId().equals(analysis.familyId()) || !analysis.accessible()) {
            throw new ContextException(FORBIDDEN, "confirmedAnalysis");
        }
        validateTarget(inputs.target(), access.familyId(), inputs.businessDate());

        var profile = profiles.findLatest(userId)
                .filter(value -> value.investmentType() != null && value.preferenceType() != null
                        && value.preferenceAssessment() != null
                        && value.preferenceAssessment() != ProfileInput.PreferenceAssessment.INCOMPLETE)
                .orElseThrow(() -> new ContextException(PROFILE_INCOMPLETE, "investmentProfile"));
        if (inputs.policyVersionId() == null) {
            throw new ContextException(UPSTREAM_UNAVAILABLE, "policyVersion");
        }
        String versionCode = policies.findVersionCode(inputs.policyVersionId())
                .filter(value -> !value.isBlank())
                .orElseThrow(() -> new ContextException(UPSTREAM_UNAVAILABLE, "policyVersion"));
        CatalogReference catalog = inputs.catalog();
        if (catalog == null || catalog.version() == null || catalog.version().isBlank() || catalog.asOf() == null) {
            throw new ContextException(UPSTREAM_UNAVAILABLE, "catalogVersion");
        }

        var comparison = compareBudget(inputs.householdBudget(), analysis.budgetReferenceMonth(), inputs.target());
        var issues = insuranceIssues(inputs.insurance(), profile.incomeStabilityScore(), comparison,
                inputs.householdBudget());
        return new RecommendationContext(userId, access.familyId(), analysis.id(), inputs.target(),
                inputs.businessDate(), profile, inputs.policyVersionId(), versionCode, catalog,
                inputs.householdBudget(), comparison, inputs.insurance(), issues, access.applicantFacts());
    }

    private void validateTarget(Target target, UUID familyId, LocalDate businessDate) {
        if (target == null || (target.goalId() == null && target.draftKey() == null)) {
            throw ContextException.invalid("target");
        }
        if (!familyId.equals(target.familyId())) {
            throw new ContextException(FORBIDDEN, "target");
        }
        if (businessDate == null || target.targetDate() == null || !target.targetDate().isAfter(businessDate)
                || target.remainingMonths() <= 0) {
            throw ContextException.invalid("targetDate");
        }
        if (target.targetAmountKrw() <= 0) {
            throw ContextException.invalid("targetAmountKrw");
        }
        if (target.monthlyBudgetKrw() <= 0) {
            throw ContextException.invalid("monthlyBudgetKrw");
        }
    }

    private BudgetComparison compareBudget(HouseholdBudget budget, YearMonth referenceMonth, Target target) {
        if (budget == null || budget.availableKrw() == null || referenceMonth == null
                || !referenceMonth.equals(budget.month()) || budget.basis() != BEFORE_SERVICE_PAYMENTS
                || budget.sourceVersion() == null || budget.sourceVersion().isBlank()) {
            return BudgetComparison.UNAVAILABLE;
        }
        // A03 decides whether an excess is reported or blocks recommendation after the team contract is settled.
        return target.monthlyBudgetKrw() > budget.availableKrw()
                ? BudgetComparison.EXCEEDS_AVAILABLE : BudgetComparison.WITHIN_AVAILABLE;
    }

    private List<InsuranceInputIssue> insuranceIssues(InsuranceInput insurance, Integer score,
                                                      BudgetComparison comparison, HouseholdBudget budget) {
        List<InsuranceInputIssue> issues = new ArrayList<>();
        if (insurance == null || !Boolean.TRUE.equals(insurance.insuranceOptIn())) {
            issues.add(InsuranceInputIssue.OPT_IN_NOT_CONFIRMED);
        }
        if (insurance == null || !Boolean.TRUE.equals(insurance.insuranceRiskAcknowledged())) {
            issues.add(InsuranceInputIssue.RISK_NOT_ACKNOWLEDGED);
        }
        if (score == null) {
            issues.add(InsuranceInputIssue.INCOME_STABILITY_UNKNOWN);
        } else if (score < 3) {
            issues.add(InsuranceInputIssue.INCOME_STABILITY_BELOW_MINIMUM);
        }
        if (comparison == BudgetComparison.UNAVAILABLE) {
            issues.add(InsuranceInputIssue.HOUSEHOLD_BUDGET_UNAVAILABLE);
        }
        if (budget == null || budget.otherConfirmedPaymentsKrw() == null || budget.otherConfirmedPaymentsKrw() < 0
                || budget.unrepresentedObligationsKrw() == null || budget.unrepresentedObligationsKrw() < 0) {
            issues.add(InsuranceInputIssue.HOUSEHOLD_COMMITMENTS_UNKNOWN);
        }
        return List.copyOf(issues);
    }

    public record Inputs(FamilyAccess access, ConfirmedAnalysis analysis, Target target, LocalDate businessDate,
                         UUID policyVersionId, CatalogReference catalog, HouseholdBudget householdBudget,
                         InsuranceInput insurance) {
    }

    public record FamilyAccess(UUID userId, UUID familyId, boolean activeMember, boolean validConsent,
                               boolean sharingAllowed, ApplicantFacts applicantFacts) {
    }

    public record ConfirmedAnalysis(UUID id, UUID familyId, boolean confirmed, boolean accessible,
                                    YearMonth budgetReferenceMonth) {
    }
}
