package com.woori.childasset.global.demo;

import com.woori.childasset.family.api.FamilyAccessApi;
import com.woori.childasset.family.api.FamilyPermission;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Local fixtures only. Never disables FK checks; a failed reset rolls back entirely. */
@Service
@Profile("local")
public class LocalDemoResetService {
    private static final Set<String> DEMO_FAMILIES = Set.of(
        "b1dc353e-d90e-41dd-9b05-0f3b67c6df58", "eb8637dc-52d3-44da-b72f-97534643f052");
    private final NamedParameterJdbcTemplate jdbc;
    private final FamilyAccessApi access;
    public LocalDemoResetService(NamedParameterJdbcTemplate jdbc, FamilyAccessApi access) {
        this.jdbc = jdbc; this.access = access;
    }
    @Transactional
    public void reset(UUID actor, UUID family) {
        if (!DEMO_FAMILIES.contains(family.toString())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        access.requirePermission(actor, family, FamilyPermission.MANAGE_CHILD_GOAL);
        List<String> families = List.of(family.toString());
        // Same family lock as goal writes, preventing a partially overlapping save.
        ids("SELECT id FROM families WHERE id IN (:ids) FOR UPDATE", families);
        List<String> children = ids("SELECT id FROM children WHERE family_id IN (:ids)", families);
        List<String> goals = ids("SELECT id FROM goals WHERE child_id IN (:ids)", children);
        List<String> plans = ids("SELECT id FROM plans WHERE goal_id IN (:ids)", goals);
        List<String> items = ids("SELECT id FROM plan_revision_items WHERE plan_id IN (:ids)", plans);
        List<String> holdings = ids("SELECT id FROM plan_holdings WHERE plan_item_id IN (:ids)", items);
        List<String> events = ids("SELECT id FROM review_events WHERE family_id IN (:ids)", families);
        List<String> reviews = ids("SELECT id FROM plan_reviews WHERE event_id IN (:ids)", events);
        List<String> rounds = ids("SELECT id FROM plan_change_approval_rounds WHERE event_id IN (:ids)", events);
        List<String> runs = ids("SELECT id FROM recommendation_runs WHERE family_id IN (:ids)", families);
        List<String> candidates = ids("SELECT id FROM recommendation_candidates WHERE run_id IN (:ids)", runs);
        var simulations = new java.util.HashSet<>(ids("SELECT id FROM plan_simulations WHERE run_id IN (:ids)", runs));
        simulations.addAll(ids("SELECT simulation_id FROM plan_revisions WHERE plan_id IN (:ids)", plans));
        simulations.addAll(ids("SELECT simulation_id FROM plan_review_options WHERE review_id IN (:ids)", reviews));
        simulations.addAll(ids("SELECT simulation_id FROM initial_plan_intents WHERE family_id IN (:ids)", families));
        List<String> intents = ids("SELECT id FROM initial_plan_intents WHERE family_id IN (:ids)", families);
        List<String> analyses = ids("SELECT id FROM finance_analyses WHERE family_id IN (:ids)", families);
        List<String> collections = ids("SELECT id FROM finance_collection_runs WHERE family_id IN (:ids)", families);
        List<String> guardians = ids("SELECT user_id FROM family_members WHERE family_id IN (:ids) AND status='ACTIVE'", families);

        delete("banking_operations", "holding_id", holdings);
        delete("goal_maturity_receipts", "goal_id", goals);
        delete("plan_holdings", "id", holdings);
        delete("plan_change_history", "event_id", events);
        delete("plan_change_apply_requests", "event_id", events);
        delete("plan_change_approvals", "approval_round_id", rounds);
        delete("plan_change_approval_rounds", "id", rounds);
        delete("plan_review_options", "review_id", reviews);
        delete("plan_reviews", "id", reviews);
        delete("push_deliveries", "event_id", events);
        delete("review_events", "id", events);
        delete("initial_plan_confirmations", "intent_id", intents);
        delete("initial_plan_intents", "id", intents);
        execute("UPDATE plan_simulations SET base_plan_id=NULL, base_revision_no=NULL WHERE id IN (:ids)", List.copyOf(simulations));
        execute("UPDATE plan_revision_items SET origin_item_id=NULL, replaces_item_id=NULL WHERE id IN (:ids)", items);
        delete("plan_revision_items", "id", items);
        delete("plan_revisions", "plan_id", plans);
        delete("plan_simulations", "id", List.copyOf(simulations));
        delete("plans", "id", plans);
        delete("goals", "id", goals);
        delete("children", "id", children);
        delete("recommendation_candidate_items", "candidate_id", candidates);
        delete("recommendation_candidates", "id", candidates);
        delete("recommendation_runs", "id", runs);
        delete("be2_initial_plan_confirmation_requests", "family_id", families);
        delete("be2_initial_goal_requests", "family_id", families);
        delete("be2_initial_goal_drafts", "family_id", families);
        delete("finance_confirmation_requests", "family_id", families);
        delete("finance_analysis_decisions", "analysis_id", analyses);
        delete("finance_monthly_values", "family_id", families);
        delete("finance_analyses", "id", analyses);
        delete("finance_analysis_scopes", "family_id", families);
        delete("finance_collection_months", "run_id", collections);
        delete("finance_collection_runs", "id", collections);
        // A profile referenced outside this demo is shared history and must be preserved.
        execute("DELETE FROM risk_preferences WHERE user_id IN (:ids) AND id NOT IN (SELECT risk_preference_id FROM recommendation_runs) AND id NOT IN (SELECT risk_preference_id FROM plan_simulations WHERE risk_preference_id IS NOT NULL)", guardians);
        delete("finance_consents", "family_id", families);
        execute("UPDATE family_members SET guardian_relationship=NULL WHERE family_id IN (:ids)", families);
    }
    private List<String> ids(String sql, List<String> values) {
        return values.isEmpty() ? List.of() : jdbc.queryForList(sql, Map.of("ids", values), String.class);
    }
    private void execute(String sql, List<String> values) {
        if (!values.isEmpty()) jdbc.update(sql, Map.of("ids", values));
    }
    private void delete(String table, String column, List<String> values) {
        execute("DELETE FROM " + table + " WHERE " + column + " IN (:ids)", values);
    }
}
