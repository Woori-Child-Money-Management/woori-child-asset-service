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
    private final Clock clock;

    public InitialPlanService(Access access, FinanceAnalysisService finance, GoalStore store,
                              CurrentPlans plans, Clock clock) {
        this.access = access;
        this.finance = finance;
        this.store = store;
        this.plans = plans;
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
                    LocalDate.now(clock), analysis.analysisId());
            var result = draft(family, state, composition, analysis);
            requireCurrentAnalysis(actor, family, analysis.analysisId(), true);
            state.saveComposition(composition);
            state.saveCreateReplay(actor, key, new CreateReplay(request, result));
            return result;
        });
    }

    public Draft read(UUID actor, UUID family, UUID ref) {
        requireAccess(actor, family, false);
        return store.inFamily(family, state -> {
            var analysis = requireAnalysis(actor, family, false);
            var result = draft(family, state, findComposition(state, ref), analysis);
            requireCurrentAnalysis(actor, family, analysis.analysisId(), false);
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
                    current.startDate(), analysis.analysisId());
            var result = draft(family, state, updated, analysis);
            requireCurrentAnalysis(actor, family, analysis.analysisId(), true);
            state.saveComposition(updated);
            return result;
        });
    }

    private Draft draft(UUID family, FamilyState state, Composition composition, ConfirmedAnalysis analysis) {
        long contributions = 0;
        for (var active : state.activeGoals()) {
            var plan = plans.find(family, active.goalId()).orElseThrow(() -> new GoalFailure(UPSTREAM_UNAVAILABLE));
            if (!active.planId().equals(plan.planId()) || plan.revision() < 1) {
                throw new GoalFailure(UPSTREAM_UNAVAILABLE);
            }
            for (long amount : plan.itemMonthlyContributionsKrw()) {
                if (amount < 0) {
                    throw new GoalFailure(UPSTREAM_UNAVAILABLE);
                }
                contributions = Math.addExact(contributions, amount);
            }
        }
        long remaining = Math.subtractExact(analysis.monthlyAvailableKrw(), contributions);
        var budget = new Budget(analysis.analysisMonths(), analysis.confirmedAt(), analysis.monthlyAvailableKrw(),
                contributions, remaining, remaining < 0);
        return new Draft(composition.id(), composition.version(), "DRAFT", composition.child(), composition.goal(),
                composition.targetDate(), composition.confirmedAnalysisId(), "NONE", null, budget);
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
        var current = access.find(actor, family);
        if (current == null || !current.guardians().contains(actor) || (leaderOnly && !actor.equals(current.leader()))) {
            throw new GoalFailure(FORBIDDEN);
        }
        return current;
    }

    @FunctionalInterface
    public interface Access {
        // Return the current active guardian roster and leader after checking feature access.
        FamilyAccess find(UUID actor, UUID family);
    }

    public record FamilyAccess(UUID leader, Set<UUID> guardians) {
        public FamilyAccess {
            guardians = Set.copyOf(guardians);
        }
    }
}
