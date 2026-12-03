package com.woori.childasset.householdfinance.goal;

import com.woori.childasset.portfolio.context.application.RecommendationContext.*;
import com.woori.childasset.portfolio.context.application.RecommendationContextService.*;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationResult.FutureCashflow;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationService.VerifiedFacts;
import com.woori.childasset.portfolio.recommendation.application.RecommendationSource.RequestContext;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Profile("local")
@Component
class InitialDraftRecommendationContext {
    private static final String DEMO_CATALOG = "catalog-20261201";
    private static final String DEMO_POLICY = "f08-demo-v5.2-v1";

    private final JdbcClient jdbc;
    private final Clock clock;

    InitialDraftRecommendationContext(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock.withZone(ZoneId.of("Asia/Seoul"));
    }

    RequestContext load(UUID actor, UUID family, InitialPlan.Draft draft) {
        LocalDate today = LocalDate.now(clock);
        var month = draft.budget().analysisMonths().stream().max(java.time.YearMonth::compareTo)
                .orElseThrow(() -> new GoalFailure(GoalFailure.Code.UPSTREAM_UNAVAILABLE));
        UUID policy = jdbc.sql("SELECT id FROM recommendation_policy_versions WHERE version_code=?")
                .param(DEMO_POLICY).query(String.class).optional().map(UUID::fromString)
                .orElseThrow(() -> new GoalFailure(GoalFailure.Code.UPSTREAM_UNAVAILABLE));
        var goal = draft.goal();
        int remainingMonths = Math.toIntExact(ChronoUnit.MONTHS.between(today, draft.targetDate()));
        // These option approvals are only for the fixed local catalog fixture.
        Set<UUID> eligible = Set.copyOf(jdbc.sql("""
                SELECT o.id FROM products p JOIN product_options o ON o.product_id=p.id
                WHERE p.catalog_version=? AND p.status='ACTIVE' AND o.status='ACTIVE'
                  AND (p.product_code,o.option_code) IN (
                    ('P010002352','D01-OPEN'), ('P010000110','S02-12'), ('BB040','F01-OPEN'), ('CB334','F09-OPEN'))
                """).param(DEMO_CATALOG).query(String.class).list().stream().map(UUID::fromString).toList());
        var inputs = new Inputs(
                new FamilyAccess(actor, family, true, true, true, new ApplicantFacts(today.minusYears(30), List.of())),
                new ConfirmedAnalysis(draft.confirmedAnalysisId(), family, true, true, month),
                new Target(family, draft.compositionRef(), null, draft.targetDate(), remainingMonths,
                        goal.targetAmountKrw(), goal.monthlyBudgetKrw()),
                today, policy, new CatalogReference(DEMO_CATALOG, today),
                new HouseholdBudget(draft.budget().monthlyAvailableKrw(), month, BudgetBasis.BEFORE_SERVICE_PAYMENTS,
                        draft.confirmedAnalysisId().toString(), draft.budget().householdMonthlyContributionKrw(), 0L),
                null);
        return new RequestContext(inputs, new VerifiedFacts(eligible, Set.of(), FutureCashflow.UNAVAILABLE));
    }
}
