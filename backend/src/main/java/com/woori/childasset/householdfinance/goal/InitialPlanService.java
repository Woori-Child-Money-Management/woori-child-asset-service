package com.woori.childasset.householdfinance.goal;

import static com.woori.childasset.householdfinance.goal.GoalFailure.Code.*;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;

import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.ConfirmedAnalysis;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService;
import com.woori.childasset.householdfinance.goal.GoalStore.*;
import com.woori.childasset.householdfinance.goal.InitialPlan.*;

public final class InitialPlanService {
    private final Access access;
    private final FinanceAnalysisService finance;
    private final GoalStore store;
    private final CurrentPlans plans;
    private final SelectedSimulations simulations;
    private final Clock clock;

    public InitialPlanService(Access access, FinanceAnalysisService finance, GoalStore store,
                              CurrentPlans plans, SelectedSimulations simulations, Clock clock) {
        this.access = access;
        this.finance = finance;
        this.store = store;
        this.plans = plans;
        this.simulations = simulations;
        this.clock = clock;
    }

    public Draft create(UUID actor, UUID family, UUID key, Create input) {
        requireAccess(actor, family, true);
        if (key == null || input == null || (input.existingChildId() == null) == (input.child() == null)) {
            throw new GoalFailure(INVALID_INPUT);
        }
        var request = new Create(input.existingChildId(), input.child() == null ? null : validateChild(input.child()),
                validateTarget(input.goal()));
        return store.inFamily(family, state -> {
            var analysis = requireAnalysis(actor, family, true);
            var replay = state.findCreateReplay(actor, key);
            if (replay.isPresent()) {
                if (!replay.get().request().equals(request)) {
                    throw new GoalFailure(IDEMPOTENCY_CONFLICT);
                }
                requireCurrentAnalysis(actor, family, replay.get().result().confirmedAnalysisId(), true);
                return replay.get().result();
            }
            Child child = request.existingChildId() == null ? draftChild(request.child())
                    : state.findChild(request.existingChildId()).orElseThrow(() -> new GoalFailure(NOT_FOUND));
            requireNoActiveGoal(state, child.childId());
            var composition = new Composition(UUID.randomUUID(), 1, child, request.goal(),
                    LocalDate.now(clock), analysis.analysisId(), null, null);
            var result = draft(family, state, composition, analysis);
            requireCurrentAnalysis(actor, family, analysis.analysisId(), true);
            validateMonthlyBudget(result);
            state.saveComposition(composition);
            state.saveCreateReplay(actor, key, new CreateReplay(request, result));
            return result;
        });
    }

    public Draft read(UUID actor, UUID family, UUID ref) {
        requireAccess(actor, family, false);
        return store.inFamily(family, state -> {
            var analysis = requireAnalysis(actor, family, false);
            var composition = findComposition(state, ref);
            var result = draft(family, state, composition, analysis);
            requireCurrentAnalysis(actor, family, analysis.analysisId(), false);
            return result;
        });
    }

    <T> T withRecommendationDraft(UUID actor, UUID family, UUID ref, Integer version,
                                  java.util.function.Function<Draft, T> work) {
        requireAccess(actor, family, true);
        if (version == null || version < 1) throw new GoalFailure(INVALID_INPUT);
        return store.inFamily(family, state -> {
            var composition = findComposition(state, ref);
            if (composition.applied() != null) throw new GoalFailure(STALE_CONTEXT);
            if (composition.version() != version) throw new GoalFailure(REVISION_CONFLICT);
            var analysis = requireAnalysis(actor, family, true);
            if (!analysis.analysisId().equals(composition.confirmedAnalysisId())) {
                throw new GoalFailure(STALE_CONTEXT);
            }
            var draft = draft(family, state, composition, analysis);
            validateMonthlyBudget(draft);
            var result = work.apply(draft);
            requireCurrentAnalysis(actor, family, analysis.analysisId(), true);
            return result;
        });
    }

    public Draft edit(UUID actor, UUID family, UUID ref, Edit edit) {
        requireAccess(actor, family, true);
        if (edit == null || edit.expectedDraftVersion() == null || edit.expectedDraftVersion() < 1
                || (edit.child() == null && edit.goal() == null)) {
            throw new GoalFailure(INVALID_INPUT);
        }
        return store.inFamily(family, state -> {
            var analysis = requireAnalysis(actor, family, true);
            var current = findComposition(state, ref);
            if (current.applied() != null) {
                throw new GoalFailure(STALE_CONTEXT);
            }
            if (current.version() != edit.expectedDraftVersion()) {
                throw new GoalFailure(REVISION_CONFLICT);
            }
            Child child = current.child();
            if (edit.child() != null) {
                if (child.childId() != null) {
                    throw new GoalFailure(INVALID_INPUT);
                }
                child = draftChild(validateChild(edit.child()));
            }
            requireNoActiveGoal(state, child.childId());
            var target = edit.goal() == null ? current.goal() : mergeTarget(current.goal(), edit.goal());
            var updated = new Composition(ref, Math.incrementExact(current.version()), child, target,
                    current.startDate(), analysis.analysisId(), null, null);
            var result = draft(family, state, updated, analysis);
            requireCurrentAnalysis(actor, family, analysis.analysisId(), true);
            validateMonthlyBudget(result);
            state.saveComposition(updated);
            return result;
        });
    }

    public Applied confirm(UUID actor, UUID family, UUID ref, UUID key, Confirm input) {
        requireAccess(actor, family, Action.CONFIRM);
        if (key == null || input == null || input.simulationId() == null || input.expectedDraftVersion() == null
                || input.expectedDraftVersion() < 1) {
            throw new GoalFailure(INVALID_INPUT);
        }
        return store.inFamily(family, state -> {
            requireAccess(actor, family, Action.CONFIRM);
            var current = findComposition(state, ref);
            var replay = state.findConfirmationReplay(ref, actor, key);
            if (replay.isPresent()) {
                if (!replay.get().request().equals(input)) throw new GoalFailure(IDEMPOTENCY_CONFLICT);
                return replay.get().result();
            }
            if (current.version() != input.expectedDraftVersion()) throw new GoalFailure(REVISION_CONFLICT);
            if (current.applied() != null) {
                if (!input.simulationId().equals(current.confirmedSimulationId())) throw new GoalFailure(STALE_CONTEXT);
                state.saveConfirmationReplay(ref, actor, key, new ConfirmationReplay(input, current.applied()));
                return current.applied();
            }

            var analysis = requireAnalysis(actor, family, true);
            if (!analysis.analysisId().equals(current.confirmedAnalysisId())) throw new GoalFailure(STALE_CONTEXT);
            var draft = draft(family, state, current, analysis);
            validateMonthlyBudget(draft);
            var simulation = simulations.findSelected(family, current, input.simulationId())
                    .orElseThrow(() -> new GoalFailure(PLAN_NOT_CONFIRMABLE));
            if (!simulation.simulationId().equals(input.simulationId()) || simulation.draftVersion() != current.version()
                    || simulation.baselineRevision() != 0) {
                throw new GoalFailure(PLAN_NOT_CONFIRMABLE);
            }
            var child = current.child();
            requireNoActiveGoal(state, child.childId());
            child = child.childId() == null ? new Child(UUID.randomUUID(), child.displayName(), child.birthDate())
                    : state.findChild(child.childId()).orElseThrow(() -> new GoalFailure(NOT_FOUND));
            UUID goalId = UUID.randomUUID();
            var plan = state.saveInitial(new InitialSave(current.id(), current.version(), current.confirmedAnalysisId(),
                    child, goalId, current.goal(), current.startDate(), current.targetDate(), actor, actor,
                    clock.instant(), simulation, key, draft));
            if (plan == null || plan.planId() == null || plan.revision() != 1) {
                throw new GoalFailure(UPSTREAM_UNAVAILABLE);
            }

            requireAccess(actor, family, Action.CONFIRM);
            requireCurrentAnalysis(actor, family, current.confirmedAnalysisId(), true);
            var result = new Applied(child.childId(), goalId, plan.planId(), plan.revision());
            state.saveComposition(current.confirmed(simulation.simulationId(), result));
            state.saveConfirmationReplay(ref, actor, key, new ConfirmationReplay(input, result));
            return result;
        });
    }

    public GoalDetails activeGoal(UUID actor, UUID childId) {
        UUID family = store.familyForChild(childId).orElseThrow(() -> new GoalFailure(NOT_FOUND));
        requireAccess(actor, family, false);
        return store.inFamily(family, state -> {
            var analysis = requireAnalysis(actor, family, false);
            state.findChild(childId).orElseThrow(() -> new GoalFailure(NOT_FOUND));
            var active = state.findActiveGoal(childId);
            GoalDetails result = new GoalDetails(null, null);
            if (active.isPresent()) {
                var goal = active.get();
                var plan = requireCurrentPlan(family, goal.goalId(), goal.planId());
                var summary = new GoalSummary(goal.goalId(), childId, goal.goalName(),
                        goal.targetAmountKrw(), goal.targetDate(), goal.monthlyBudgetKrw(),
                        "ACTIVE", LocalDate.now(clock).isAfter(goal.targetDate()));
                result = new GoalDetails(summary, new PlanSummary(plan.planId(), plan.revision(), contributionOf(plan)));
            }
            requireCurrentAnalysis(actor, family, analysis.analysisId(), false);
            return result;
        });
    }

    public void deactivate(UUID actor, UUID goalId) {
        UUID family = store.familyForGoal(goalId).orElseThrow(() -> new GoalFailure(NOT_FOUND));
        requireAccess(actor, family, Action.DELETE);
        store.inFamily(family, state -> {
            var analysis = requireAnalysis(actor, family, false);
            var goal = state.findGoal(goalId).orElseThrow(() -> new GoalFailure(NOT_FOUND));
            requireCurrentAnalysis(actor, family, analysis.analysisId(), false);
            requireAccess(actor, family, Action.DELETE);
            if (goal.active()) {
                state.deactivate(goalId, clock.instant());
            }
            return null;
        });
    }

    private Draft draft(UUID family, FamilyState state, Composition composition, ConfirmedAnalysis analysis) {
        long contributions = 0;
        for (var active : state.activeGoals()) {
            contributions = Math.addExact(contributions,
                    contributionOf(requireCurrentPlan(family, active.goalId(), active.planId())));
        }
        long remaining = Math.subtractExact(analysis.monthlyAvailableKrw(), contributions);
        var budget = new Budget(analysis.analysisMonths(), analysis.confirmedAt(), analysis.monthlyAvailableKrw(),
                contributions, remaining, remaining < 0);
        var applied = composition.applied();
        String approvalStatus = applied == null ? "NONE" : "APPLIED";
        var child = applied == null ? composition.child()
                : state.findChild(applied.childId()).orElseThrow(() -> new GoalFailure(UPSTREAM_UNAVAILABLE));
        return new Draft(composition.id(), composition.version(), applied == null ? "DRAFT" : "CONFIRMED",
                child, composition.goal(), composition.targetDate(), composition.confirmedAnalysisId(), approvalStatus,
                null, budget);
    }

    private static void validateMonthlyBudget(Draft draft) {
        long remaining = draft.budget().remainingKrw();
        if (draft.goal().monthlyBudgetKrw() > remaining) {
            throw GoalFailure.budgetExceeded(remaining);
        }
    }

    private CurrentPlan requireCurrentPlan(UUID family, UUID goal, UUID planId) {
        var plan = plans.find(family, goal).orElseThrow(() -> new GoalFailure(DATA_CONFLICT));
        if (planId == null || !planId.equals(plan.planId()) || plan.revision() < 1) {
            throw new GoalFailure(DATA_CONFLICT);
        }
        return plan;
    }

    private static long contributionOf(CurrentPlan plan) {
        try {
            return plan.totalMonthlyContributionKrw();
        } catch (IllegalArgumentException | ArithmeticException exception) {
            throw new GoalFailure(DATA_CONFLICT);
        }
    }

    static Composition findComposition(FamilyState state, UUID ref) {
        return state.findComposition(ref).orElseThrow(() -> new GoalFailure(NOT_FOUND));
    }

    static void requireNoActiveGoal(FamilyState state, UUID childId) {
        if (childId != null && state.activeGoals().stream().anyMatch(goal -> goal.childId().equals(childId))) {
            throw new GoalFailure(ACTIVE_GOAL_EXISTS);
        }
    }

    private ChildInput validateChild(ChildInput child) {
        if (child.birthDate() == null || child.birthDate().isAfter(LocalDate.now(clock))) {
            throw new GoalFailure(INVALID_INPUT);
        }
        return new ChildInput(validateName(child.displayName(), 50), child.birthDate());
    }

    private static Child draftChild(ChildInput child) {
        return new Child(null, child.displayName(), child.birthDate());
    }

    private static Target validateTarget(Target goal) {
        if (goal == null || goal.targetAmountKrw() == null || goal.targetAmountKrw() < 10_000
                || goal.targetAmountKrw() > 1_000_000_000L || goal.durationMonths() == null
                || goal.durationMonths() < 1 || goal.durationMonths() > 360 || goal.monthlyBudgetKrw() == null
                || goal.monthlyBudgetKrw() < 10_000 || goal.monthlyBudgetKrw() > 100_000_000L) {
            throw new GoalFailure(INVALID_INPUT);
        }
        return new Target(goal.targetAmountKrw(), goal.durationMonths(), goal.monthlyBudgetKrw(),
                validateName(goal.goalName(), 30));
    }

    private static Target mergeTarget(Target current, Target patch) {
        return validateTarget(new Target(patch.targetAmountKrw() == null ? current.targetAmountKrw() : patch.targetAmountKrw(),
                patch.durationMonths() == null ? current.durationMonths() : patch.durationMonths(),
                patch.monthlyBudgetKrw() == null ? current.monthlyBudgetKrw() : patch.monthlyBudgetKrw(),
                patch.goalName() == null ? current.goalName() : patch.goalName()));
    }

    private static String validateName(String value, int maxLength) {
        if (value == null) {
            throw new GoalFailure(INVALID_INPUT);
        }
        String trimmed = value.strip();
        if (trimmed.isEmpty() || trimmed.codePointCount(0, trimmed.length()) > maxLength) {
            throw new GoalFailure(INVALID_INPUT);
        }
        return trimmed;
    }

    ConfirmedAnalysis requireAnalysis(UUID actor, UUID family, boolean leaderOnly) {
        requireAccess(actor, family, leaderOnly);
        return finance.latestConfirmed(actor, family).orElseThrow(() -> new GoalFailure(NO_ACCESSIBLE_CONFIRMED));
    }

    void requireCurrentAnalysis(UUID actor, UUID family, UUID id, boolean leaderOnly) {
        if (!requireAnalysis(actor, family, leaderOnly).analysisId().equals(id)) {
            throw new GoalFailure(STALE_CONTEXT);
        }
    }

    FamilyAccess requireAccess(UUID actor, UUID family, boolean leaderOnly) {
        return requireAccess(actor, family, leaderOnly ? Action.EDIT : Action.READ);
    }

    FamilyAccess requireAccess(UUID actor, UUID family, Action action) {
        var current = access.find(actor, family, action);
        if (current == null || !current.guardians().contains(actor)
                || (action != Action.READ && !actor.equals(current.leader()))) {
            throw new GoalFailure(FORBIDDEN);
        }
        return current;
    }

    @FunctionalInterface
    public interface Access {
        // Return the current active guardian roster and leader after checking feature access.
        FamilyAccess find(UUID actor, UUID family, Action action);
    }

    public enum Action { READ, EDIT, CONFIRM, DELETE }

    public record FamilyAccess(UUID leader, Set<UUID> guardians) {
        public FamilyAccess {
            guardians = Set.copyOf(guardians);
        }
    }
}
