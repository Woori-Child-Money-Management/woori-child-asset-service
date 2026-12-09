package com.woori.childasset.portfolio.plan.persistence;

import com.woori.childasset.portfolio.adjustment.application.PortfolioAdjustmentRequest.Item;
import com.woori.childasset.portfolio.allocation.application.AllocationResult.PolicyVersion;
import com.woori.childasset.portfolio.context.application.RecommendationContext.Target;
import com.woori.childasset.portfolio.plan.application.PlanDetail;
import com.woori.childasset.portfolio.plan.application.PlanDetail.PlanItem;
import com.woori.childasset.portfolio.product.application.EffectiveProductConditions;
import com.woori.childasset.portfolio.product.application.ProductSnapshot.RefundQuote;
import com.woori.childasset.portfolio.recommendation.application.RecommendationException;
import com.woori.childasset.portfolio.recommendation.application.RecommendationException.Code;
import com.woori.childasset.portfolio.recommendation.application.RecommendationResult.ForecastItem;
import com.woori.childasset.portfolio.recommendation.application.RecommendationResult.ScenarioAmounts;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Repository
public class PlanRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public PlanRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public Optional<Goal> findGoal(UUID goalId) {
        return jdbc.query("""
                SELECT c.family_id, g.target_amount_krw, g.target_date, g.monthly_budget_krw, g.status
                FROM goals g JOIN children c ON c.id = g.child_id WHERE g.id = ?
                """, (row, index) -> new Goal(goalId, id(row, "family_id"), row.getLong("target_amount_krw"),
                row.getObject("target_date", LocalDate.class), row.getLong("monthly_budget_krw"),
                "ACTIVE".equals(row.getString("status"))), goalId.toString()).stream().findFirst();
    }

    /** All writers must acquire this lock before reading or replacing the family's current plans. */
    public void lockFamily(UUID familyId) {
        if (jdbc.queryForList("SELECT id FROM families WHERE id = ? FOR UPDATE", String.class, familyId.toString()).isEmpty()) {
            throw new RecommendationException(Code.NOT_FOUND);
        }
    }

    public Optional<UUID> findPlanId(UUID goalId) {
        var ids = jdbc.queryForList("SELECT id FROM plans WHERE goal_id = ?", String.class, goalId.toString());
        if (ids.size() > 1) {
            throw new RecommendationException(Code.DATA_CONFLICT);
        }
        return ids.stream().findFirst().map(UUID::fromString);
    }

    public Optional<Integer> currentRevision(UUID planId) {
        return jdbc.queryForList("""
                SELECT revision_no FROM plan_revisions
                WHERE plan_id = ? AND is_current AND current_plan_key = plan_id
                """, Integer.class, planId.toString()).stream().findFirst();
    }

    public Optional<Replay> findReplay(UUID planId, UUID key) {
        return jdbc.query("""
                SELECT revision_no, save_request_hash FROM plan_revisions WHERE plan_id = ? AND save_request_key = ?
                """, (row, index) -> new Replay(row.getInt("revision_no"), row.getString("save_request_hash")),
                planId.toString(), key.toString()).stream().findFirst();
    }

    public long otherMonthlyPayments(Goal goal) {
        Long amount = jdbc.queryForObject("""
                SELECT CASE WHEN COUNT(DISTINCT g.id) = COUNT(r.revision_no)
                                  AND COUNT(DISTINCT g.id) = COUNT(*)
                                  AND COALESCE(MIN(r.monthly_contribution_krw), 0) >= 0
                            THEN COALESCE(SUM(r.monthly_contribution_krw), 0) END
                FROM goals g JOIN children c ON g.child_id = c.id
                LEFT JOIN plans p ON p.goal_id = g.id
                LEFT JOIN plan_revisions r ON r.plan_id = p.id AND r.is_current AND r.current_plan_key = p.id
                WHERE c.family_id = ? AND g.status = 'ACTIVE' AND g.id <> ?
                """, Long.class, goal.familyId().toString(), goal.id().toString());
        if (amount == null) {
            throw new RecommendationException(Code.DATA_CONFLICT);
        }
        return amount;
    }

    public Optional<Simulation> findSimulation(UUID simulationId) {
        return jdbc.query("""
                SELECT s.*, r.family_id, r.confirmed_analysis_id
                FROM plan_simulations s JOIN recommendation_runs r ON r.id = s.run_id
                WHERE s.id = ?
                """, (row, index) -> new Simulation(simulationId, id(row, "family_id"), id(row, "confirmed_analysis_id"),
                id(row, "run_id"), id(row, "candidate_id"), id(row, "base_plan_id"),
                row.getObject("base_revision_no", Integer.class), id(row, "policy_version_id"), id(row, "risk_preference_id"),
                row.getString("catalog_version"), row.getBoolean("can_confirm") && "VALID".equals(row.getString("status")),
                instant(row, "valid_until"), row.getLong("budget_krw"), row.getLong("allocated_krw"),
                row.getLong("unallocated_krw"), row.getObject("expected_amount_krw", Long.class),
                row.getLong("registered_assets_krw"), row.getLong("secured_maturity_amount_krw"),
                row.getString("forecast_basis"), read(row, "input_snapshot", SimulationInput.class),
                read(row, "allocation_snapshot", SimulationAllocation.class), read(row, "scenario_snapshot", ScenarioAmounts.class)),
                simulationId.toString()).stream().findFirst();
    }

    public void save(Goal goal, PlanWrite write, Simulation simulation, Map<String, ?> budgetSnapshot) {
        var plan = write.planId().toString();
        if (write.expectedRevision() == 0) {
            jdbc.update("INSERT INTO plans (id, goal_id, created_at) VALUES (?,?,?)",
                    plan, goal.id().toString(), Timestamp.from(write.now()));
        } else {
            int updated = jdbc.update("""
                    UPDATE plan_revisions SET is_current = false, current_plan_key = NULL
                    WHERE plan_id = ? AND revision_no = ? AND is_current AND current_plan_key = plan_id
                    """, plan, write.expectedRevision());
            if (updated != 1) {
                throw new RecommendationException(Code.REVISION_CONFLICT);
            }
        }
        int revision = write.expectedRevision() + 1;
        long expected = simulation.expectedAmountKrw();
        var rate = achievementRate(expected, goal.targetAmountKrw());
        var assumptions = new ForecastAssumptions(simulation.scenarios(), "NEW_CONTRIBUTIONS_ONLY",
                simulation.forecastBasis(), simulation.input().policy().versionCode(), simulation.catalogVersion());
        jdbc.update("""
                INSERT INTO plan_revisions (
                    plan_id, revision_no, simulation_id, is_current, current_plan_key, monthly_contribution_krw,
                    target_amount_krw, target_date, expected_amount_krw, shortfall_krw, surplus_krw, achievement_rate,
                    confirmed_at, budget_snapshot_krw, unallocated_krw, policy_version_id, catalog_version,
                    forecast_assumptions, household_budget_snapshot, registered_assets_krw, secured_maturity_amount_krw,
                    confirmed_by_user_id, save_request_key, save_request_hash
                ) VALUES (?,?,?,true,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """, plan, revision, simulation.id().toString(), plan, simulation.allocatedKrw(),
                goal.targetAmountKrw(), goal.targetDate(), expected, Math.max(0L, goal.targetAmountKrw() - expected),
                Math.max(0L, expected - goal.targetAmountKrw()),
                rate.precision() <= 14 ? rate : null,
                Timestamp.from(write.now()), simulation.budgetKrw(), simulation.unallocatedKrw(),
                simulation.policyId().toString(), simulation.catalogVersion(), json.writeValueAsString(assumptions),
                json.writeValueAsString(budgetSnapshot), simulation.registeredAssetsKrw(), simulation.securedMaturityAmountKrw(),
                write.actorId().toString(), write.key().toString(), write.hash());
        int position = 0;
        for (var entry : simulation.allocation().items().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            var item = entry.getValue();
            int term = item.refundQuote() == null ? item.input().paymentMonths()
                    : Math.toIntExact(item.refundQuote().contractTermMonths());
            jdbc.update("""
                    INSERT INTO plan_revision_items (
                        id, plan_id, revision_no, product_option_id, position_no, monthly_amount_krw, term_months,
                        option_snapshot, payment_months, item_status, expected_receipt_krw, forecast_snapshot
                    ) VALUES (?,?,?,?,?,?,?,?,?,'PLANNED',?,?)
                    """, UUID.randomUUID().toString(), plan, revision, entry.getKey().toString(), ++position,
                    item.forecast().monthlyAmountKrw(), term, json.writeValueAsString(item), item.forecast().paymentMonths(),
                    item.forecast().expectedReceiptKrw(), json.writeValueAsString(item.forecast()));
        }
    }

    public PlanDetail readPlan(UUID goalId, UUID planId, int revision) {
        var items = jdbc.query("""
                SELECT id, item_status, forecast_snapshot FROM plan_revision_items
                WHERE plan_id = ? AND revision_no = ? ORDER BY position_no
                """, (row, index) -> new PlanItem(id(row, "id"), row.getString("item_status"),
                read(row, "forecast_snapshot", ForecastItem.class)), planId.toString(), revision);
        return jdbc.query("SELECT * FROM plan_revisions WHERE plan_id = ? AND revision_no = ?", (row, index) -> {
            var assumptions = read(row, "forecast_assumptions", ForecastAssumptions.class);
            var metadata = new LinkedHashMap<String, Object>();
            if (assumptions != null) {
                if (assumptions.policyVersion() != null) {
                    metadata.put("policyVersion", assumptions.policyVersion());
                }
                if (assumptions.catalogVersion() != null) {
                    metadata.put("catalogVersion", assumptions.catalogVersion());
                }
            }
            Long expected = row.getObject("expected_amount_krw", Long.class);
            long target = row.getLong("target_amount_krw");
            var rate = row.getBigDecimal("achievement_rate");
            return new PlanDetail(planId, goalId, revision, row.getLong("budget_snapshot_krw"),
                    row.getLong("monthly_contribution_krw"), row.getLong("unallocated_krw"), target,
                    row.getObject("target_date", LocalDate.class), expected,
                    row.getObject("shortfall_krw", Long.class), row.getObject("surplus_krw", Long.class),
                    rate == null && expected != null && target > 0 ? achievementRate(expected, target) : rate,
                    instant(row, "confirmed_at"),
                    assumptions == null ? null : assumptions.forecastBasis(), assumptions == null ? null : assumptions.forecastScope(),
                    assumptions == null ? null : assumptions.scenarios(), row.getLong("registered_assets_krw"),
                    row.getLong("secured_maturity_amount_krw"), "NOT_STARTED",
                    metadata, items);
        }, planId.toString(), revision).stream().findFirst()
                .orElseThrow(() -> new RecommendationException(Code.DATA_CONFLICT));
    }

    private <T> T read(ResultSet row, String column, Class<T> type) throws SQLException {
        var value = row.getString(column);
        try {
            return value == null ? null : json.readValue(value, type);
        } catch (JacksonException invalid) {
            throw new RecommendationException(Code.DATA_CONFLICT);
        }
    }

    private static BigDecimal achievementRate(long expected, long target) {
        return BigDecimal.valueOf(expected).movePointRight(2).divide(BigDecimal.valueOf(target), 6, RoundingMode.HALF_UP);
    }

    private static UUID id(ResultSet row, String column) throws SQLException {
        var value = row.getString(column);
        return value == null ? null : UUID.fromString(value);
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        var value = row.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    public record Goal(UUID id, UUID familyId, long targetAmountKrw, LocalDate targetDate, long budgetKrw, boolean active) {}
    public record Replay(int revision, String hash) {}
    public record PlanWrite(UUID planId, int expectedRevision, UUID actorId, UUID key, String hash, Instant now) {}
    public record Simulation(UUID id, UUID familyId, UUID analysisId, UUID runId, UUID candidateId, UUID basePlanId,
                             Integer baseRevision, UUID policyId, UUID riskPreferenceId, String catalogVersion,
                             boolean confirmable, Instant validUntil, long budgetKrw, long allocatedKrw, long unallocatedKrw,
                             Long expectedAmountKrw, long registeredAssetsKrw, long securedMaturityAmountKrw,
                             String forecastBasis, SimulationInput input, SimulationAllocation allocation, ScenarioAmounts scenarios) {}
    public record SimulationInput(Target target, PolicyVersion policy, RequestMode request, UUID draftKey, UUID analysisId,
                                  LocalDate businessDate, Integer draftVersion) {}
    public record RequestMode(String mode, UUID runId, UUID sourceCandidateId, long monthlyBudgetKrw,
                              Long clientRevision, List<Item> items) {}
    public record SimulationAllocation(Map<String, Long> allocation, Map<UUID, SimulationItem> items) {}
    public record SimulationItem(Item input, EffectiveProductConditions conditions, ForecastItem forecast,
                                 String calculationVersion, RefundQuote refundQuote) {}
    public record ForecastAssumptions(ScenarioAmounts scenarios, String forecastScope, String forecastBasis,
                                      String policyVersion, String catalogVersion) {}
}
