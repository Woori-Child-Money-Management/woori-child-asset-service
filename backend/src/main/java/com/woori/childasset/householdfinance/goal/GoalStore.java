package com.woori.childasset.householdfinance.goal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import com.woori.childasset.householdfinance.goal.InitialPlan.Child;
import com.woori.childasset.householdfinance.goal.InitialPlan.Create;
import com.woori.childasset.householdfinance.goal.InitialPlan.Target;

public interface GoalStore {
    // All reads and writes within an operation see one family-scoped, serialized state.
    <T> T inFamily(UUID familyId, Function<FamilyState, T> operation);
    Optional<UUID> familyForChild(UUID childId);
    Optional<UUID> familyForGoal(UUID goalId);

    interface FamilyState {
        List<Child> registeredChildren();
        Optional<Child> findChild(UUID childId);
        Optional<Composition> findComposition(UUID compositionRef);
        Optional<CreateReplay> findCreateReplay(UUID actorId, UUID key);
        void saveComposition(Composition composition);
        void saveCreateReplay(UUID actorId, UUID key, CreateReplay replay);
        List<ActiveGoal> activeGoals();
        Optional<StoredGoal> findGoal(UUID goalId);
        Optional<StoredGoal> findActiveGoal(UUID childId);
        void deactivate(UUID goalId, Instant at);
        Optional<ConfirmationReplay> findConfirmationReplay(UUID ref, UUID actorId, UUID key);
        void saveConfirmationReplay(UUID ref, UUID actorId, UUID key, ConfirmationReplay replay);
        // Delegate A06 and persist the official child/goal in this transaction. A06 must revalidate
        // the selected simulation and either join the same DB transaction or fail before any commit.
        CurrentPlan saveInitial(InitialSave save);
    }

    record Composition(UUID id, int version, Child child, Target goal, LocalDate startDate,
                       UUID confirmedAnalysisId, Approval approval, InitialPlan.Applied applied) {
        LocalDate targetDate() {
            return startDate.plusMonths(goal.durationMonths());
        }

        Composition withApproval(Approval next, InitialPlan.Applied result) {
            return new Composition(id, version, child, goal, startDate, confirmedAnalysisId, next, result);
        }
    }

    record CreateReplay(Create request, InitialPlan.Draft result) {}
    record ActiveGoal(UUID goalId, UUID childId, UUID planId) {}
    record StoredGoal(UUID goalId, UUID childId, String goalName, long targetAmountKrw, LocalDate targetDate,
                      long monthlyBudgetKrw, UUID planId, Instant deactivatedAt) {
        public StoredGoal(InitialSave input, UUID planId, Instant deactivatedAt) {
            this(input.goalId(), input.child().childId(), input.target().goalName(), input.target().targetAmountKrw(),
                    input.targetDate(), input.target().monthlyBudgetKrw(), planId, deactivatedAt);
        }

        public StoredGoal deactivated(Instant at) {
            return new StoredGoal(goalId, childId, goalName, targetAmountKrw, targetDate, monthlyBudgetKrw, planId, at);
        }

        boolean active() {
            return deactivatedAt == null;
        }
    }
    record Approval(Simulation simulation, Instant expiresAt, UUID leader, Set<UUID> required, Set<UUID> approved) {
        public Approval {
            required = Set.copyOf(required);
            approved = Set.copyOf(approved);
        }
    }
    record ConfirmationReplay(InitialPlan.Confirm request, Approval approval, InitialPlan.Confirmation result) {}
    record InitialSave(UUID compositionRef, int draftVersion, UUID confirmedAnalysisId, Child child, UUID goalId,
                       Target target, LocalDate startDate, LocalDate targetDate, UUID createdBy, UUID finalApprover,
                       Instant confirmedAt, Simulation simulation) {}

    @FunctionalInterface
    interface SelectedSimulations {
        // Read the leader's currently selected, confirmable BE3 preview for the exact draft.
        Optional<Simulation> findSelected(UUID familyId, Composition composition);
    }

    record Simulation(UUID simulationId, int draftVersion, int baselineRevision) {}

    @FunctionalInterface
    interface CurrentPlans {
        Optional<CurrentPlan> find(UUID familyId, UUID goalId);
    }

    record CurrentPlan(UUID planId, int revision, List<Long> itemMonthlyContributionsKrw) {
        public CurrentPlan {
            itemMonthlyContributionsKrw = List.copyOf(itemMonthlyContributionsKrw);
        }

        public long totalMonthlyContributionKrw() {
            if (itemMonthlyContributionsKrw.isEmpty()) {
                throw new IllegalArgumentException("A current plan requires at least one item");
            }
            long total = 0;
            for (long amount : itemMonthlyContributionsKrw) {
                if (amount < 0) {
                    throw new IllegalArgumentException("Monthly contribution cannot be negative");
                }
                total = Math.addExact(total, amount);
            }
            return total;
        }
    }
}
