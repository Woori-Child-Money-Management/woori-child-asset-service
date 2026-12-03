package com.woori.localbackend;

import com.woori.childasset.portfolio.context.application.RecommendationContext.*;
import com.woori.childasset.portfolio.context.application.RecommendationContextService.*;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationResult.FutureCashflow;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationService.VerifiedFacts;
import com.woori.childasset.portfolio.recommendation.application.RecommendationException;
import com.woori.childasset.portfolio.recommendation.application.RecommendationException.Code;
import com.woori.childasset.portfolio.recommendation.application.RecommendationSource;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

final class LocalRecommendationSource implements RecommendationSource {
    static final UUID ACTOR = UUID.fromString("c8130800-0e76-4cc9-8be3-000000000001");
    private static final UUID FAMILY = UUID.fromString("c8130800-0e76-4cc9-8be3-000000000002");
    private static final UUID GOAL = UUID.fromString("c8130800-0e76-4cc9-8be3-000000000004");
    private static final UUID ANALYSIS = UUID.fromString("c8130800-0e76-4cc9-8be3-000000000005");
    private static final LocalDate BUSINESS_DATE = LocalDate.of(2026, 12, 2);
    private static final String CATALOG = "catalog-20261201";
    private static final String POLICY = "f08-demo-v5.2-v1";

    private final JdbcTemplate jdbc;

    LocalRecommendationSource(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public RequestContext load(UUID actorId, UUID goalId) {
        if (!ACTOR.equals(actorId) || !GOAL.equals(goalId)) {
            throw new RecommendationException(Code.FORBIDDEN);
        }
        var goal = demoGoal().orElseThrow(() -> new RecommendationException(Code.FORBIDDEN));
        var policy = jdbc.query("SELECT id FROM recommendation_policy_versions WHERE version_code = ?",
                        (row, index) -> UUID.fromString(row.getString("id")), POLICY).stream().findFirst()
                .orElseThrow(() -> new RecommendationException(Code.UPSTREAM_UNAVAILABLE));
        var month = goal.referenceMonth();
        var inputs = new Inputs(
                new FamilyAccess(ACTOR, FAMILY, true, true, true, new ApplicantFacts(BUSINESS_DATE.minusYears(30), List.of())),
                new ConfirmedAnalysis(ANALYSIS, FAMILY, true, true, month),
                new Target(FAMILY, null, GOAL, goal.targetDate(),
                        Math.toIntExact(ChronoUnit.MONTHS.between(BUSINESS_DATE, goal.targetDate())),
                        goal.targetAmountKrw(), goal.monthlyBudgetKrw()),
                BUSINESS_DATE, policy, new CatalogReference(CATALOG, BUSINESS_DATE),
                new HouseholdBudget(goal.availableKrw(), month, BudgetBasis.BEFORE_SERVICE_PAYMENTS, "F08_LOCAL",
                        otherConfirmedPayments(), 0L),
                null);
        return new RequestContext(inputs, new VerifiedFacts(eligibleOptions(), Set.of(), FutureCashflow.UNAVAILABLE));
    }

    @Override
    public boolean canRead(UUID actorId, UUID familyId, UUID goalId, UUID confirmedAnalysisId) {
        return ACTOR.equals(actorId) && FAMILY.equals(familyId) && GOAL.equals(goalId)
                && ANALYSIS.equals(confirmedAnalysisId) && demoGoal().isPresent();
    }

    @Override
    public boolean canEdit(UUID actorId, UUID familyId, UUID goalId, UUID confirmedAnalysisId) {
        return canRead(actorId, familyId, goalId, confirmedAnalysisId);
    }

    private Optional<Goal> demoGoal() {
        return jdbc.query("""
                SELECT g.target_amount_krw, g.target_date, g.monthly_budget_krw, a.monthly_available_krw,
                       JSON_UNQUOTE(JSON_EXTRACT(a.analysis_months, '$[last]')) AS reference_month
                FROM goals g
                JOIN children c ON c.id = g.child_id AND g.active_child_id = c.id
                JOIN family_members m ON m.family_id = c.family_id
                JOIN users u ON u.id = m.user_id AND u.status = 'ACTIVE'
                JOIN finance_analyses a ON a.family_id = c.family_id AND a.confirmed_by_user_id = u.id
                JOIN finance_analysis_scopes s ON s.family_id = a.family_id AND s.scope_key = a.scope_key
                WHERE g.id = ? AND g.status = 'ACTIVE' AND c.family_id = ?
                    AND u.id = ? AND u.email = 'f08-local-guardian@example.test'
                    AND m.role = 'OWNER' AND m.status = 'ACTIVE' AND m.left_at IS NULL
                    AND a.id = ? AND a.status = 'CONFIRMED' AND s.calculation_version = 'F08_LOCAL'
                """, (row, index) -> new Goal(row.getLong("target_amount_krw"),
                        row.getObject("target_date", LocalDate.class), row.getLong("monthly_budget_krw"),
                        row.getLong("monthly_available_krw"),
                        YearMonth.parse(row.getString("reference_month"))),
                GOAL.toString(), FAMILY.toString(), ACTOR.toString(), ANALYSIS.toString()).stream().findFirst();
    }

    private Long otherConfirmedPayments() {
        return jdbc.queryForObject("""
                SELECT CASE WHEN COUNT(*) = COUNT(r.revision_no)
                            THEN COALESCE(SUM(r.monthly_contribution_krw), 0) END
                FROM goals g JOIN children c ON c.id = g.child_id
                LEFT JOIN plans p ON p.goal_id = g.id
                LEFT JOIN plan_revisions r ON r.plan_id = p.id AND r.current_plan_key = p.id AND r.is_current
                WHERE c.family_id = ? AND g.status = 'ACTIVE' AND g.id <> ?
                """, Long.class, FAMILY.toString(), GOAL.toString());
    }

    private Set<UUID> eligibleOptions() {
        return new HashSet<>(jdbc.query("""
                SELECT o.id FROM products p JOIN product_options o ON o.product_id = p.id
                WHERE p.catalog_version = ? AND o.status = 'ACTIVE'
                    AND (p.product_code, o.option_code) IN (
                        ('P010002352', 'D01-OPEN'), ('P010000110', 'S02-12'),
                        ('BB040', 'F01-OPEN'), ('CB334', 'F09-OPEN')
                    )
                """, (row, index) -> UUID.fromString(row.getString("id")), CATALOG));
    }

    private record Goal(long targetAmountKrw, LocalDate targetDate, long monthlyBudgetKrw,
                        long availableKrw, YearMonth referenceMonth) {}
}
