package com.woori.localbackend;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import com.woori.childasset.householdfinance.goal.ChildRepository;
import com.woori.childasset.householdfinance.goal.GoalStore;
import com.woori.childasset.householdfinance.goal.InitialPlan.Child;

final class InMemoryGoals implements GoalStore, GoalStore.CurrentPlans, ChildRepository {
    private final Map<UUID, State> families = new HashMap<>();

    InMemoryGoals(UUID seedFamily, ChildSummary seedChild) {
        var state = new State();
        state.children.put(seedChild.childId(), new Child(seedChild.childId(), seedChild.displayName(), seedChild.birthDate()));
        families.put(seedFamily, state);
    }

    @Override
    public synchronized <T> T inFamily(UUID familyId, Function<FamilyState, T> operation) {
        var working = new State();
        var current = families.get(familyId);
        if (current != null) {
            working.children.putAll(current.children);
            working.compositions.putAll(current.compositions);
            working.replays.putAll(current.replays);
        }
        T result = operation.apply(working);
        families.put(familyId, working);
        return result;
    }

    @Override
    public synchronized List<ChildSummary> findRegisteredByFamilyId(UUID familyId) {
        var state = families.get(familyId);
        return state == null ? List.of() : state.children.values().stream()
                .map(child -> new ChildSummary(child.childId(), child.displayName(), child.birthDate()))
                .sorted(java.util.Comparator.comparing(ChildSummary::childId)).toList();
    }

    @Override
    public Optional<CurrentPlan> find(UUID familyId, UUID goalId) {
        return Optional.empty();
    }

    private record ReplayKey(UUID actorId, UUID key) {}

    private static final class State implements FamilyState {
        private final Map<UUID, Child> children = new HashMap<>();
        private final Map<UUID, Composition> compositions = new HashMap<>();
        private final Map<ReplayKey, CreateReplay> replays = new HashMap<>();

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
            return List.of();
        }
    }
}
