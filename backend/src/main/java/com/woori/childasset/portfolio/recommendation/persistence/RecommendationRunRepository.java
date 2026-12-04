package com.woori.childasset.portfolio.recommendation.persistence;

import com.woori.childasset.portfolio.allocation.application.AllocationResult;
import com.woori.childasset.portfolio.context.application.RecommendationContext;
import com.woori.childasset.portfolio.evaluation.application.PortfolioEvaluationResult;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationResult;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationService.SavingsPreference;
import com.woori.childasset.portfolio.product.application.EffectiveProductConditions;
import com.woori.childasset.portfolio.recommendation.application.RecommendationException;
import com.woori.childasset.portfolio.recommendation.application.RecommendationResult;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Repository
public class RecommendationRunRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public RecommendationRunRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Transactional
    public void save(RecommendationResult result, RecommendationContext context, UUID draftKey,
                     SavingsPreference savings, Instant now, AllocationResult allocation,
                     ProductEvaluationResult products, PortfolioEvaluationResult ranking) {
        saveRun(result, context, draftKey, null, savings, now, allocation, products, ranking);
    }

    @Transactional
    public void saveDraft(RecommendationResult result, RecommendationContext context, UUID draftKey, int draftVersion,
                          SavingsPreference savings, Instant now, AllocationResult allocation,
                          ProductEvaluationResult products, PortfolioEvaluationResult ranking) {
        saveRun(result, context, draftKey, draftVersion, savings, now, allocation, products, ranking);
    }

    private void saveRun(RecommendationResult result, RecommendationContext context, UUID draftKey, Integer draftVersion,
                         SavingsPreference savings, Instant now, AllocationResult allocation,
                         ProductEvaluationResult products, PortfolioEvaluationResult ranking) {
        var target = new java.util.LinkedHashMap<String, Object>(Map.of(
                "target", context.target(),
                "businessDate", context.businessDate(), "policy", allocation.policy()));
        if (savings != null) target.put("savingsPreference", savings);
        if (draftVersion != null) target.put("draftVersion", draftVersion);
        var insurance = context.insurance();
        jdbc.update("""
                INSERT INTO recommendation_runs (
                    id, family_id, requested_by_user_id, draft_key, confirmed_analysis_id, risk_preference_id,
                    target_input_snapshot, status, created_at, policy_version_id, catalog_version, mode,
                    insurance_opt_in, insurance_risk_acknowledged, insurance_acknowledged_at, insurance_notice_version,
                    monthly_budget_krw, unallocated_krw, catalog_snapshot, allocation_snapshot, product_scores,
                    result_summary, household_budget_snapshot, expires_at
                ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """,
                result.runId().toString(), context.familyId().toString(), context.userId().toString(), draftKey.toString(),
                context.confirmedAnalysisId().toString(), context.profile().riskPreferenceId().toString(),
                json.writeValueAsString(target),
                result.status().name(), Timestamp.from(now), context.policyVersionId().toString(),
                context.catalog().version(), result.mode(), insurance == null ? null : insurance.insuranceOptIn(),
                insurance == null ? null : insurance.insuranceRiskAcknowledged(),
                insurance == null || insurance.acknowledgedAt() == null ? null : Timestamp.from(insurance.acknowledgedAt()),
                insurance == null ? null : insurance.noticeVersion(), result.monthlyBudgetKrw(), result.unallocatedKrw(),
                json.writeValueAsString(context.catalog()),
                json.writeValueAsString(Map.of("initial", allocation, "afterProductEvaluation", products.allocations())),
                json.writeValueAsString(Map.of("exclusions", products.exclusions(), "portfolioExclusions", ranking.exclusions(),
                        "insuranceIssues", context.insuranceInputIssues())),
                json.writeValueAsString(result),
                context.householdBudget() == null ? null : json.writeValueAsString(context.householdBudget()),
                Timestamp.from(result.expiresAt()));

        for (var ranked : ranking.recommendations()) {
            var candidate = result.topPortfolios().get(ranked.rank() - 1);
            var combination = ranked.portfolio().combination();
            jdbc.update("""
                    INSERT INTO recommendation_candidates (
                        id, run_id, rank_no, score_details, candidate_key, score, expected_amount_krw,
                        pessimistic_amount_krw, optimistic_amount_krw, warnings_json, recommendation_reasons
                    ) VALUES (?,?,?,?,?,?,?,?,?,?,?)
                    """,
                    candidate.candidateId().toString(), result.runId().toString(), ranked.rank(),
                    json.writeValueAsString(Map.of("metrics", candidate.metrics(), "weights", candidate.weights())),
                    combination.candidateKey(), candidate.score(), candidate.expectedAmountKrw(),
                    candidate.scenarios().pessimistic(), candidate.scenarios().optimistic(),
                    json.writeValueAsString(candidate.warnings()), json.writeValueAsString(candidate.recommendationReasons()));
            for (var item : combination.items()) {
                saveItem(candidate.candidateId(), item);
            }
        }
    }

    private void saveItem(UUID candidateId, ProductEvaluationResult.Candidate item) {
        var option = Map.of("productId", item.productId(), "productCode", item.productCode(),
                "optionCode", item.optionCode(), "conditions", item.conditions());
        var forecast = new ForecastSnapshot(item.forecast(), item.refundQuote());
        jdbc.update("""
                INSERT INTO recommendation_candidate_items (
                    candidate_id, product_option_id, proposed_monthly_krw, term_months,
                    option_snapshot, forecast_snapshot, product_score_snapshot
                ) VALUES (?,?,?,?,?,?,?)
                """,
                candidateId.toString(), item.optionId().toString(), item.applicableMonthlyKrw(),
                item.group().calculationMonths(), json.writeValueAsString(option), json.writeValueAsString(forecast),
                json.writeValueAsString(item.scores()));
    }

    public Optional<StoredRun> find(UUID runId) {
        return jdbc.query("""
                SELECT family_id, confirmed_analysis_id,
                       JSON_UNQUOTE(JSON_EXTRACT(target_input_snapshot, '$.target.goalId')) AS goal_id, result_summary
                FROM recommendation_runs WHERE id = ?
                """,
                (row, index) -> new StoredRun(UUID.fromString(row.getString("family_id")),
                        UUID.fromString(row.getString("confirmed_analysis_id")), row.getString("goal_id"),
                        row.getString("result_summary")), runId.toString()).stream().findFirst();
    }

    public Optional<StoredRun> findDraft(UUID runId, UUID familyId, UUID draftKey, int draftVersion) {
        return jdbc.query("""
                SELECT family_id, confirmed_analysis_id, result_summary
                FROM recommendation_runs WHERE id=? AND family_id=? AND draft_key=?
                AND JSON_EXTRACT(target_input_snapshot, '$.draftVersion') = ?
                """,
                (row, index) -> new StoredRun(familyId, UUID.fromString(row.getString("confirmed_analysis_id")),
                        null, row.getString("result_summary")), runId.toString(), familyId.toString(),
                draftKey.toString(), draftVersion).stream().findFirst();
    }

    public Optional<AdjustmentCandidate> findCandidate(UUID runId, UUID candidateId) {
        return jdbc.query("""
                SELECT r.family_id, r.confirmed_analysis_id, r.draft_key, r.risk_preference_id, r.policy_version_id,
                       JSON_EXTRACT(r.target_input_snapshot, '$.policy') AS policy,
                       JSON_EXTRACT(r.allocation_snapshot, '$.initial.riskCapAmountsKrw') AS risk_limits
                FROM recommendation_runs r JOIN recommendation_candidates c ON c.run_id = r.id
                WHERE r.id = ? AND c.id = ?
                """, (row, index) -> new AdjustmentCandidate(
                        UUID.fromString(row.getString("family_id")), UUID.fromString(row.getString("confirmed_analysis_id")),
                        UUID.fromString(row.getString("draft_key")), UUID.fromString(row.getString("risk_preference_id")),
                        UUID.fromString(row.getString("policy_version_id")),
                        json.readValue(row.getString("policy"), AllocationResult.PolicyVersion.class),
                        json.readValue(row.getString("risk_limits"), AllocationResult.RiskAmounts.class),
                        findCandidateItems(candidateId)), runId.toString(), candidateId.toString()).stream().findFirst();
    }

    private List<AdjustmentItem> findCandidateItems(UUID candidateId) {
        return jdbc.query("""
                SELECT product_option_id, term_months, option_snapshot FROM recommendation_candidate_items
                WHERE candidate_id = ?
                """, (row, index) -> new AdjustmentItem(UUID.fromString(row.getString("product_option_id")),
                        row.getInt("term_months"), json.readValue(row.getString("option_snapshot"), OptionSnapshot.class)),
                candidateId.toString());
    }

    public RecommendationResult readSnapshot(StoredRun run) {
        try {
            if (run.snapshot() != null) {
                var result = json.readValue(run.snapshot(), RecommendationResult.class);
                if (result != null && result.expiresAt() != null) {
                    return result;
                }
            }
        } catch (JacksonException ignored) {
            // Historical or malformed snapshots cannot be applied.
        }
        throw new RecommendationException(RecommendationException.Code.DATA_CONFLICT);
    }

    public record StoredRun(UUID familyId, UUID confirmedAnalysisId, String goalId, String snapshot) {}

    public record AdjustmentCandidate(UUID familyId, UUID analysisId, UUID draftKey, UUID riskPreferenceId,
                                      UUID policyId, AllocationResult.PolicyVersion policy,
                                      AllocationResult.RiskAmounts riskLimits, List<AdjustmentItem> items) {}

    public record AdjustmentItem(UUID optionId, int contractMonths, OptionSnapshot option) {}

    public record OptionSnapshot(UUID productId, String productCode, String optionCode,
                                 EffectiveProductConditions conditions) {}

    private record ForecastSnapshot(
            com.woori.childasset.portfolio.evaluation.application.ProductForecastCalculator.Forecast forecast,
            com.woori.childasset.portfolio.product.application.ProductSnapshot.RefundQuote refundQuote) {}
}
