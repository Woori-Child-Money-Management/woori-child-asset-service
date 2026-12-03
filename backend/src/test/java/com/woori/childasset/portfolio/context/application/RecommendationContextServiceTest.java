package com.woori.childasset.portfolio.context.application;

import com.woori.childasset.portfolio.context.application.RecommendationContext.HouseholdBudget;
import com.woori.childasset.portfolio.context.application.RecommendationContext.InsuranceInput;
import com.woori.childasset.portfolio.context.application.RecommendationContext.Target;
import com.woori.childasset.portfolio.context.application.RecommendationContextService.ConfirmedAnalysis;
import com.woori.childasset.portfolio.context.application.RecommendationContextService.FamilyAccess;
import com.woori.childasset.portfolio.context.application.RecommendationContextService.Inputs;
import com.woori.childasset.portfolio.context.persistence.RecommendationPolicyRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Optional;
import java.util.UUID;

import static com.woori.childasset.portfolio.context.application.ContextException.Code.FORBIDDEN;
import static com.woori.childasset.portfolio.context.application.ContextException.Code.INVALID_INPUT;
import static com.woori.childasset.portfolio.context.application.ContextException.Code.PROFILE_INCOMPLETE;
import static com.woori.childasset.portfolio.context.application.ContextException.Code.UPSTREAM_UNAVAILABLE;
import static com.woori.childasset.portfolio.context.application.ProfileInput.InvestmentType.BALANCED_RISK;
import static com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceAssessment.BALANCED_UNKNOWN;
import static com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceAssessment.INCOMPLETE;
import static com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceType.BALANCED;
import static com.woori.childasset.portfolio.context.application.RecommendationContext.BudgetBasis.AFTER_SERVICE_PAYMENTS;
import static com.woori.childasset.portfolio.context.application.RecommendationContext.BudgetBasis.BEFORE_SERVICE_PAYMENTS;
import static com.woori.childasset.portfolio.context.application.RecommendationContext.BudgetComparison.EXCEEDS_AVAILABLE;
import static com.woori.childasset.portfolio.context.application.RecommendationContext.BudgetComparison.UNAVAILABLE;
import static com.woori.childasset.portfolio.context.application.RecommendationContext.InsuranceInputIssue.HOUSEHOLD_BUDGET_UNAVAILABLE;
import static com.woori.childasset.portfolio.context.application.RecommendationContext.InsuranceInputIssue.INCOME_STABILITY_BELOW_MINIMUM;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RecommendationContextServiceTest {

    private static final UUID USER = UUID.randomUUID();
    private static final UUID FAMILY = UUID.randomUUID();
    private static final UUID DRAFT = UUID.randomUUID();
    private static final UUID ANALYSIS = UUID.randomUUID();
    private static final UUID POLICY = UUID.randomUUID();
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);
    private static final YearMonth MONTH = YearMonth.from(TODAY);

    private final InvestmentProfileService profiles = mock(InvestmentProfileService.class);
    private final RecommendationPolicyRepository policies = mock(RecommendationPolicyRepository.class);
    private final RecommendationContextService service = new RecommendationContextService(profiles, policies);

    @Test
    void bindsDraftAndVersionsAndReportsBudgetExcessWithoutChangingTheBudget() {
        var profile = readyProfile(3);
        var insurance = new InsuranceInput(true, true, Instant.EPOCH, "notice-v1");
        var budget = new HouseholdBudget(80_000L, MONTH, BEFORE_SERVICE_PAYMENTS, "be2-v1", 0L, 0L);

        var context = service.create(USER, inputs(target(FAMILY), budget, insurance));

        assertThat(context.target().goalId()).isNull();
        assertThat(context.target().draftKey()).isEqualTo(DRAFT);
        assertThat(context.target().monthlyBudgetKrw()).isEqualTo(100_000);
        assertThat(context.confirmedAnalysisId()).isEqualTo(ANALYSIS);
        assertThat(context.profile()).isEqualTo(profile);
        assertThat(context.policyVersionCode()).isEqualTo("v5.2");
        assertThat(context.budgetComparison()).isEqualTo(EXCEEDS_AVAILABLE);
        assertThat(context.insurance()).isEqualTo(insurance);
        assertThat(context.insuranceInputIssues()).isEmpty();
    }

    @Test
    void doesNotRestoreAnUnconfirmedAfterPaymentBudgetAndKeepsInsuranceIssuesSeparate() {
        readyProfile(2);
        var budget = new HouseholdBudget(80_000L, MONTH, AFTER_SERVICE_PAYMENTS, "be2-v1", 20_000L, 0L);
        var insurance = new InsuranceInput(null, false, null, null);

        var context = service.create(USER, inputs(target(FAMILY), budget, insurance));

        assertThat(context.budgetComparison()).isEqualTo(UNAVAILABLE);
        assertThat(context.householdBudget()).isEqualTo(budget);
        assertThat(context.insuranceInputIssues()).containsExactly(
                INCOME_STABILITY_BELOW_MINIMUM, HOUSEHOLD_BUDGET_UNAVAILABLE);
    }

    @Test
    void insuranceConfirmationDoesNotAffectEligibilityIssues() {
        readyProfile(3);
        var budget = new HouseholdBudget(100_000L, MONTH, BEFORE_SERVICE_PAYMENTS, "be2-v1", 0L, 0L);
        var declined = new InsuranceInput(false, false, null, null);

        assertThat(service.create(USER, inputs(target(FAMILY), budget, declined)).insuranceInputIssues()).isEmpty();
        assertThat(service.create(USER, inputs(target(FAMILY), budget, null)).insuranceInputIssues()).isEmpty();
    }

    @Test
    void rejectsAnotherFamilysTargetBeforeReadingProfile() {
        assertThatThrownBy(() -> service.create(USER, inputs(target(UUID.randomUUID()), null, null)))
                .isInstanceOfSatisfying(ContextException.class, e -> assertThat(e.code()).isEqualTo(FORBIDDEN));
        verifyNoInteractions(profiles, policies);
    }

    @Test
    void rejectsPastTargetsAndIncompleteProfiles() {
        var past = new Target(FAMILY, DRAFT, null, TODAY.minusDays(1), 12, 1_000_000L, 100_000L);
        assertThatThrownBy(() -> service.create(USER, inputs(past, null, null)))
                .isInstanceOfSatisfying(ContextException.class, e -> assertThat(e.code()).isEqualTo(INVALID_INPUT));

        when(profiles.findLatest(USER)).thenReturn(Optional.of(new InvestmentProfile(UUID.randomUUID(), 1,
                BALANCED_RISK, BALANCED, 3, INCOMPLETE, Instant.EPOCH)));
        assertThatThrownBy(() -> service.create(USER, inputs(target(FAMILY), null, null)))
                .isInstanceOfSatisfying(ContextException.class, e -> assertThat(e.code()).isEqualTo(PROFILE_INCOMPLETE));
    }

    @Test
    void neverInventsAMissingPolicyVersion() {
        readyProfile(3);
        when(policies.findVersionCode(POLICY)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(USER, inputs(target(FAMILY), null, null)))
                .isInstanceOfSatisfying(ContextException.class, e -> {
                    assertThat(e.code()).isEqualTo(UPSTREAM_UNAVAILABLE);
                    assertThat(e.field()).isEqualTo("policyVersion");
                });
    }

    private InvestmentProfile readyProfile(Integer score) {
        var profile = new InvestmentProfile(UUID.randomUUID(), 2, BALANCED_RISK, BALANCED, score,
                BALANCED_UNKNOWN, Instant.EPOCH);
        when(profiles.findLatest(USER)).thenReturn(Optional.of(profile));
        when(policies.findVersionCode(POLICY)).thenReturn(Optional.of("v5.2"));
        return profile;
    }

    private Target target(UUID family) {
        return new Target(family, DRAFT, null, TODAY.plusYears(10), 120, 1_000_000L, 100_000L);
    }

    private Inputs inputs(Target target, HouseholdBudget budget, InsuranceInput insurance) {
        return new Inputs(new FamilyAccess(USER, FAMILY, true, true, true, null),
                new ConfirmedAnalysis(ANALYSIS, FAMILY, true, true, MONTH), target, TODAY, POLICY,
                new RecommendationContext.CatalogReference("catalog-v1", TODAY), budget, insurance);
    }
}
