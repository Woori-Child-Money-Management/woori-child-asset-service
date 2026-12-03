package com.woori.childasset.householdfinance.goal;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import com.woori.childasset.householdfinance.goal.InitialPlan.Child;
import com.woori.childasset.householdfinance.goal.InitialPlan.Create;
import com.woori.childasset.householdfinance.goal.InitialPlan.Target;

public interface GoalStore {
    // All reads and writes within an operation see one family-scoped, serialized state.
    <T> T inFamily(UUID familyId, Function<FamilyState, T> operation);

    interface FamilyState {
        Optional<Child> findChild(UUID childId);
        Optional<Composition> findComposition(UUID compositionRef);
        Optional<CreateReplay> findCreateReplay(UUID actorId, UUID key);
        void saveComposition(Composition composition);
        void saveCreateReplay(UUID actorId, UUID key, CreateReplay replay);
        List<ActiveGoal> activeGoals();
    }

    record Composition(UUID id, int version, Child child, Target goal, LocalDate startDate,
                       UUID confirmedAnalysisId) {
        LocalDate targetDate() {
            return startDate.plusMonths(goal.durationMonths());
        }
    }

    record CreateReplay(Create request, InitialPlan.Draft result) {}
    record ActiveGoal(UUID goalId, UUID childId, UUID planId) {}

    @FunctionalInterface
    interface CurrentPlans {
        Optional<CurrentPlan> find(UUID familyId, UUID goalId);
    }

    record CurrentPlan(UUID planId, int revision, List<Long> itemMonthlyContributionsKrw) {
        public CurrentPlan {
            itemMonthlyContributionsKrw = List.copyOf(itemMonthlyContributionsKrw);
        }
    }
}
