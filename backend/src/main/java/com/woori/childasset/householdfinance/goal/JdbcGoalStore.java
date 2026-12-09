package com.woori.childasset.householdfinance.goal;

import com.woori.childasset.portfolio.plan.application.PlanConfirmationService;
import org.springframework.beans.factory.ObjectProvider;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.woori.childasset.householdfinance.goal.InitialPlan.Child;
import tools.jackson.databind.ObjectMapper;

public final class JdbcGoalStore implements GoalStore {
    private static final String CHILDREN = """
            SELECT id, display_name, birth_date FROM children WHERE family_id = :family
            """;
    private static final String GOALS = """
            SELECT g.id, g.child_id, g.title, g.target_amount_krw, g.target_date,
                   g.monthly_budget_krw, g.status, g.updated_at, p.id AS plan_id
            FROM goals g JOIN children c ON c.id = g.child_id
            LEFT JOIN plans p ON p.goal_id = g.id
            WHERE c.family_id = :family
            """;

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final TransactionTemplate transaction;
    private final PlanConfirmationService confirmations;
    private final ObjectProvider<InitialDraftRecommendationContext> contexts;

    JdbcGoalStore(JdbcClient jdbc, ObjectMapper json, PlatformTransactionManager transactions,
                  PlanConfirmationService confirmations, ObjectProvider<InitialDraftRecommendationContext> contexts) {
        this.jdbc = jdbc;
        this.json = json;
        this.confirmations = confirmations;
        this.contexts = contexts;
        transaction = new TransactionTemplate(transactions);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Override
    public <T> T inFamily(UUID familyId, Function<FamilyState, T> work) {
        return transaction.execute(status -> {
            String family = familyId.toString();
            if (jdbc.sql("SELECT id FROM families WHERE id = ? FOR UPDATE").param(family)
                    .query(String.class).optional().isEmpty()) {
                throw new GoalFailure(GoalFailure.Code.NOT_FOUND);
            }
            return work.apply(new Family(family));
        });
    }

    @Override
    public Optional<UUID> familyForChild(UUID childId) {
        return jdbc.sql("SELECT family_id FROM children WHERE id = ?").param(childId.toString())
                .query(String.class).optional().map(UUID::fromString);
    }

    @Override
    public Optional<UUID> familyForGoal(UUID goalId) {
        return jdbc.sql("SELECT c.family_id FROM goals g JOIN children c ON c.id = g.child_id WHERE g.id = ?")
                .param(goalId.toString()).query(String.class).optional().map(UUID::fromString);
    }

    private final class Family implements FamilyState {
        private final String family;

        Family(String family) {
            this.family = family;
        }

        @Override
        public List<Child> registeredChildren() {
            return jdbc.sql(CHILDREN + " ORDER BY created_at, id").param("family", family)
                    .query((row, index) -> mapChild(row)).list();
        }

        @Override
        public Optional<Child> findChild(UUID id) {
            return jdbc.sql(CHILDREN + " AND id = :id").param("family", family).param("id", id.toString())
                    .query((row, index) -> mapChild(row)).optional();
        }

        @Override
        public Optional<Composition> findComposition(UUID id) {
            return jdbc.sql("SELECT draft_snapshot FROM be2_initial_goal_drafts WHERE family_id = ? AND id = ?")
                    .params(family, id.toString()).query(String.class).optional()
                    .map(value -> json.readValue(value, Composition.class));
        }

        @Override
        public Optional<CreateReplay> findCreateReplay(UUID actor, UUID key) {
            return jdbc.sql("""
                    SELECT replay_snapshot FROM be2_initial_goal_requests
                    WHERE family_id = ? AND guardian_id = ? AND request_key = ?
                    """).params(family, actor.toString(), key.toString()).query(String.class).optional()
                    .map(value -> json.readValue(value, CreateReplay.class));
        }

        @Override
        public void saveComposition(Composition value) {
            String snapshot = json.writeValueAsString(value);
            int updated = jdbc.sql("UPDATE be2_initial_goal_drafts SET draft_snapshot = ? WHERE family_id = ? AND id = ?")
                    .params(snapshot, family, value.id().toString()).update();
            if (updated == 0) {
                jdbc.sql("INSERT INTO be2_initial_goal_drafts (id, family_id, draft_snapshot) VALUES (?, ?, ?)")
                        .params(value.id().toString(), family, snapshot).update();
            }
        }

        @Override
        public void saveCreateReplay(UUID actor, UUID key, CreateReplay replay) {
            jdbc.sql("""
                    INSERT INTO be2_initial_goal_requests (family_id, guardian_id, request_key, replay_snapshot)
                    VALUES (?, ?, ?, ?)
                    """).params(family, actor.toString(), key.toString(), json.writeValueAsString(replay)).update();
        }

        @Override
        public List<ActiveGoal> activeGoals() {
            return jdbc.sql(GOALS + " AND g.status = 'ACTIVE'").param("family", family)
                    .query((row, index) -> new ActiveGoal(id(row, "id"), id(row, "child_id"), id(row, "plan_id"))).list();
        }

        @Override
        public Optional<StoredGoal> findGoal(UUID id) {
            return oneGoal(" AND g.id = :id", id);
        }

        @Override
        public Optional<StoredGoal> findActiveGoal(UUID child) {
            return oneGoal(" AND g.child_id = :id AND g.status = 'ACTIVE'", child);
        }

        private Optional<StoredGoal> oneGoal(String condition, UUID id) {
            var found = jdbc.sql(GOALS + condition).param("family", family).param("id", id.toString())
                    .query((row, index) -> mapGoal(row)).list();
            if (found.size() > 1) {
                throw new GoalFailure(GoalFailure.Code.DATA_CONFLICT);
            }
            return found.stream().findFirst();
        }

        @Override
        public void deactivate(UUID goal, Instant at) {
            jdbc.sql("""
                    UPDATE goals g JOIN children c ON c.id = g.child_id
                    SET g.status = 'INACTIVE', g.active_child_id = NULL, g.updated_at = :at
                    WHERE g.id = :id AND c.family_id = :family AND g.status = 'ACTIVE'
                    """).param("at", LocalDateTime.ofInstant(at, ZoneOffset.UTC)).param("id", goal.toString())
                    .param("family", family).update();
        }

        @Override
        public Optional<ConfirmationReplay> findConfirmationReplay(UUID ref, UUID actor, UUID key) {
            return jdbc.sql("""
                    SELECT replay_snapshot FROM be2_initial_plan_confirmation_requests
                    WHERE family_id=? AND composition_ref=? AND guardian_id=? AND request_key=?
                    """).params(family, ref.toString(), actor.toString(), key.toString()).query(String.class).optional()
                    .map(snapshot -> json.readValue(snapshot, ConfirmationReplay.class));
        }

        @Override
        public void saveConfirmationReplay(UUID ref, UUID actor, UUID key, ConfirmationReplay replay) {
            jdbc.sql("""
                    INSERT INTO be2_initial_plan_confirmation_requests
                        (family_id,composition_ref,guardian_id,request_key,replay_snapshot)
                    VALUES (?,?,?,?,?)
                    """).params(family, ref.toString(), actor.toString(), key.toString(),
                    json.writeValueAsString(replay)).update();
        }

        @Override
        public CurrentPlan saveInitial(InitialSave request) {
            var source = contexts.getIfAvailable();
            if (source == null) throw new GoalFailure(GoalFailure.Code.UPSTREAM_UNAVAILABLE);
            var actor = request.finalApprover();
            var supplied = source.load(actor, UUID.fromString(family), request.draft());
            var child = request.child();
            var timestamp = LocalDateTime.ofInstant(request.confirmedAt(), ZoneOffset.UTC);
            if (findChild(child.childId()).isEmpty()) {
                jdbc.sql("INSERT INTO children(id,family_id,display_name,birth_date,created_at) VALUES (?,?,?,?,?)")
                        .params(child.childId().toString(), family, child.displayName(), child.birthDate(), timestamp)
                        .update();
            }
            var target = request.target();
            jdbc.sql("""
                    INSERT INTO goals(id,child_id,title,target_amount_krw,target_date,monthly_budget_krw,
                        status,active_child_id,created_at,updated_at)
                    VALUES (?,?,?,?,?,?,'ACTIVE',?,?,?)
                    """).params(request.goalId().toString(), child.childId().toString(), target.goalName(),
                    target.targetAmountKrw(), request.targetDate(), target.monthlyBudgetKrw(),
                    child.childId().toString(), timestamp, timestamp).update();
            var saved = confirmations.confirmInitialDraft(actor, request.goalId(), request.simulation().simulationId(),
                    request.draftVersion(), request.requestKey(), supplied);
            return new CurrentPlan(saved.planId(), saved.revision(), saved.items().stream()
                    .map(item -> item.forecast().monthlyAmountKrw()).toList());
        }
    }

    private static Child mapChild(ResultSet row) throws SQLException {
        return new Child(id(row, "id"), row.getString("display_name"), row.getObject("birth_date", LocalDate.class));
    }

    private static StoredGoal mapGoal(ResultSet row) throws SQLException {
        var inactiveAt = "ACTIVE".equals(row.getString("status")) ? null
                : row.getObject("updated_at", LocalDateTime.class).toInstant(ZoneOffset.UTC);
        return new StoredGoal(id(row, "id"), id(row, "child_id"), row.getString("title"),
                row.getLong("target_amount_krw"), row.getObject("target_date", LocalDate.class),
                row.getLong("monthly_budget_krw"), id(row, "plan_id"), inactiveAt);
    }

    private static UUID id(ResultSet row, String column) throws SQLException {
        String value = row.getString(column);
        return value == null ? null : UUID.fromString(value);
    }
}
