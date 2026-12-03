package com.woori.localbackend;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Consumer;

import com.woori.childasset.householdfinance.goal.ChildRepository;
import com.woori.childasset.householdfinance.dashboard.DashboardQueryService.BaseForecast;
import com.woori.childasset.householdfinance.dashboard.DashboardQueryService.Portfolio;
import com.woori.childasset.householdfinance.dashboard.DashboardQueryService.Product;
import com.woori.childasset.householdfinance.goal.GoalStore;
import com.woori.childasset.householdfinance.goal.InitialPlan.Child;

final class InMemoryGoals implements GoalStore, GoalStore.CurrentPlans, GoalStore.SelectedSimulations, ChildRepository {
    private final Map<UUID, State> families = new HashMap<>();
    private final Consumer<InitialSave> afterInitialWrite;

    InMemoryGoals(UUID seedFamily, ChildSummary seedChild) {
        this(seedFamily, seedChild, ignored -> {});
    }

    InMemoryGoals(UUID seedFamily, ChildSummary seedChild, Consumer<InitialSave> afterInitialWrite) {
        this.afterInitialWrite = afterInitialWrite;
        var state = new State(afterInitialWrite);
        state.children.put(seedChild.childId(), new Child(seedChild.childId(), seedChild.displayName(), seedChild.birthDate()));
        families.put(seedFamily, state);
    }

    @Override
    public synchronized <T> T inFamily(UUID familyId, Function<FamilyState, T> operation) {
        var working = new State(afterInitialWrite);
        var current = families.get(familyId);
        if (current != null) {
            working.children.putAll(current.children);
            working.compositions.putAll(current.compositions);
            working.replays.putAll(current.replays);
            working.confirmations.putAll(current.confirmations);
            working.initial.putAll(current.initial);
            working.inputs.putAll(current.inputs);
            working.plans.putAll(current.plans);
        }
        T result = operation.apply(working);
        families.put(familyId, working);
        return result;
    }

    @Override
    public synchronized List<ChildSummary> findRegisteredByFamilyId(UUID familyId) {
        var state = families.get(familyId);
        return state == null ? List.of() : state.registeredChildren().stream()
                .map(child -> new ChildSummary(child.childId(), child.displayName(), child.birthDate()))
                .toList();
    }

    @Override
    public synchronized Optional<UUID> familyForChild(UUID childId) {
        return families.entrySet().stream().filter(entry -> entry.getValue().children.containsKey(childId))
                .map(Map.Entry::getKey).findFirst();
    }

    @Override
    public synchronized Optional<UUID> familyForGoal(UUID goalId) {
        return families.entrySet().stream().filter(entry -> entry.getValue().initial.containsKey(goalId))
                .map(Map.Entry::getKey).findFirst();
    }

    @Override
    public synchronized Optional<CurrentPlan> find(UUID familyId, UUID goalId) {
        var state = families.get(familyId);
        return state == null ? Optional.empty() : Optional.ofNullable(state.plans.get(goalId));
    }

    synchronized Optional<Portfolio> findCurrentPortfolio(UUID familyId, UUID goalId) {
        var state = families.get(familyId);
        if (state == null || state.initial.get(goalId) == null) {
            return Optional.empty();
        }
        var input = state.inputs.get(goalId);
        return find(familyId, goalId).map(plan -> {
            long target = input.target().targetAmountKrw();
            LocalDate date = input.targetDate();
            var forecast = new BaseForecast(target, date, target - 2_000, 2_000L);
            var regular = new Product(UUID.fromString("50000000-0000-0000-0000-000000000001"), "시연 정기적금",
                    "SAVINGS", "시연은행", plan.itemMonthlyContributionsKrw().get(0), input.target().durationMonths(),
                    "시연용 월 적립 상품", "시연 우대조건");
            var flexible = new Product(UUID.fromString("50000000-0000-0000-0000-000000000002"), "시연 자유적금",
                    "SAVINGS", "시연은행", plan.itemMonthlyContributionsKrw().get(1), input.target().durationMonths(),
                    "시연용 자유 적립 상품", null);
            return new Portfolio(goalId, plan.planId(), plan.revision(), List.of(regular, flexible), forecast);
        });
    }

    @Override
    public Optional<Simulation> findSelected(UUID familyId, Composition composition, UUID selectedId) {
        return Optional.of(new Simulation(simulationId(composition.id(), composition.version()), composition.version(), 0));
    }

    static UUID simulationId(UUID ref, int version) {
        return UUID.nameUUIDFromBytes((ref + ":" + version).getBytes(StandardCharsets.UTF_8));
    }

    private record ReplayKey(UUID actorId, UUID key) {}
    private record ConfirmKey(UUID compositionRef, UUID actorId, UUID key) {}

    private static final class State implements FamilyState {
        private final Map<UUID, Child> children = new HashMap<>();
        private final Map<UUID, Composition> compositions = new HashMap<>();
        private final Map<ReplayKey, CreateReplay> replays = new HashMap<>();
        private final Map<ConfirmKey, ConfirmationReplay> confirmations = new HashMap<>();
        private final Map<UUID, StoredGoal> initial = new HashMap<>();
        private final Map<UUID, InitialSave> inputs = new HashMap<>();
        private final Map<UUID, CurrentPlan> plans = new HashMap<>();
        private final Consumer<InitialSave> afterInitialWrite;

        State(Consumer<InitialSave> afterInitialWrite) {
            this.afterInitialWrite = afterInitialWrite;
        }

        @Override
        public List<Child> registeredChildren() {
            return children.values().stream().sorted(Comparator.comparing(Child::childId)).toList();
        }

        @Override
        public Optional<Child> findChild(UUID childId) {
            return Optional.ofNullable(children.get(childId));
        }

        @Override
        public Optional<Composition> findComposition(UUID compositionRef) {
            return Optional.ofNullable(compositions.get(compositionRef));
        }

        @Override
        public Optional<CreateReplay> findCreateReplay(UUID actorId, UUID key) {
            return Optional.ofNullable(replays.get(new ReplayKey(actorId, key)));
        }

        @Override
        public void saveComposition(Composition composition) {
            compositions.put(composition.id(), composition);
        }

        @Override
        public void saveCreateReplay(UUID actorId, UUID key, CreateReplay replay) {
            replays.put(new ReplayKey(actorId, key), replay);
        }

        @Override
        public List<ActiveGoal> activeGoals() {
            return initial.values().stream().filter(State::isActive)
                    .map(goal -> new ActiveGoal(goal.goalId(), goal.childId(), goal.planId()))
                    .toList();
        }

        @Override
        public Optional<StoredGoal> findGoal(UUID goalId) {
            return Optional.ofNullable(initial.get(goalId));
        }

        @Override
        public Optional<StoredGoal> findActiveGoal(UUID childId) {
            return initial.values().stream().filter(State::isActive)
                    .filter(goal -> goal.childId().equals(childId)).findFirst();
        }

        @Override
        public void deactivate(UUID goalId, Instant at) {
            var goal = initial.get(goalId);
            initial.put(goalId, goal.deactivated(at));
        }

        private static boolean isActive(StoredGoal goal) {
            return goal.deactivatedAt() == null;
        }

        @Override
        public Optional<ConfirmationReplay> findConfirmationReplay(UUID ref, UUID actorId, UUID key) {
            return Optional.ofNullable(confirmations.get(new ConfirmKey(ref, actorId, key)));
        }

        @Override
        public void saveConfirmationReplay(UUID ref, UUID actorId, UUID key, ConfirmationReplay replay) {
            confirmations.put(new ConfirmKey(ref, actorId, key), replay);
        }

        @Override
        public CurrentPlan saveInitial(InitialSave save) {
            long contribution = save.target().monthlyBudgetKrw() * 94 / 100;
            long regular = save.target().monthlyBudgetKrw() * 60 / 100;
            var plan = new CurrentPlan(UUID.randomUUID(), 1, List.of(regular, contribution - regular));
            children.putIfAbsent(save.child().childId(), save.child());
            initial.put(save.goalId(), new StoredGoal(save, plan.planId(), null));
            inputs.put(save.goalId(), save);
            plans.put(save.goalId(), plan);
            afterInitialWrite.accept(save);
            return plan;
        }
    }
}
