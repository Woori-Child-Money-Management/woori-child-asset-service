package com.woori.childasset.portfolio.adjustment.persistence;

import com.woori.childasset.portfolio.adjustment.application.PortfolioAdjustmentRequest;
import com.woori.childasset.portfolio.adjustment.application.PortfolioAdjustmentResult;
import com.woori.childasset.portfolio.context.application.RecommendationContext;
import com.woori.childasset.portfolio.recommendation.persistence.RecommendationRunRepository.AdjustmentCandidate;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

@Repository
public class PortfolioAdjustmentRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public PortfolioAdjustmentRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public void save(PortfolioAdjustmentRequest request, PortfolioAdjustmentResult result, RecommendationContext context,
                     AdjustmentCandidate candidate, Map<String, ?> rowSnapshots, Instant now) {
        save(request, result, context, candidate, rowSnapshots, now, null);
    }

    public void save(PortfolioAdjustmentRequest request, PortfolioAdjustmentResult result, RecommendationContext context,
                     AdjustmentCandidate candidate, Map<String, ?> rowSnapshots, Instant now, Integer draftVersion) {
        var snapshot = new java.util.LinkedHashMap<String, Object>(Map.of(
                "request", request, "target", context.target(), "draftKey", candidate.draftKey(),
                "analysisId", candidate.analysisId(), "businessDate", context.businessDate(),
                "policy", candidate.policy()));
        if (draftVersion != null) snapshot.put("draftVersion", draftVersion);
        var input = json.writeValueAsString(snapshot);
        jdbc.update("""
                INSERT INTO plan_simulations (
                    id, calculation_type, candidate_id, target_amount_krw, target_date, budget_krw, allocated_krw,
                    unallocated_krw, expected_amount_krw, shortfall_krw, status, can_confirm, violations,
                    allocation_snapshot, scenario_snapshot, created_at, valid_until, run_id, policy_version_id,
                    catalog_version, risk_preference_id, requested_by_user_id, input_snapshot, input_hash,
                    household_budget_snapshot, forecast_basis, registered_assets_krw, secured_maturity_amount_krw,
                    warnings_json
                ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """,
                result.simulationId().toString(), "INITIAL", request.sourceCandidateId().toString(),
                context.target().targetAmountKrw(), context.target().targetDate(), result.monthlyBudgetKrw(),
                result.allocatedKrw(), result.unallocatedKrw(), result.expectedAmountKrw(), result.shortfallKrw(),
                result.status().name(), result.canConfirm(), json.writeValueAsString(result.violations()),
                json.writeValueAsString(Map.of("allocation", result.allocation(), "items", rowSnapshots)),
                result.scenarios() == null ? null : json.writeValueAsString(result.scenarios()),
                Timestamp.from(now), Timestamp.from(result.expiresAt()), request.runId().toString(),
                candidate.policyId().toString(), result.catalogVersion(), candidate.riskPreferenceId().toString(),
                context.userId().toString(), input, hash(input),
                context.householdBudget() == null ? null : json.writeValueAsString(context.householdBudget()),
                result.forecastBasis(), result.registeredAssetsKrw(), result.securedMaturityAmountKrw(),
                json.writeValueAsString(result.warnings()));
    }

    private static String hash(String input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
