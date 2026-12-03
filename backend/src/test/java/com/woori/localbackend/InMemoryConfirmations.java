package com.woori.localbackend;

import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.Intent;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.Replay;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.SaveContext;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.Store;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.Stored;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.RequestKey;

final class InMemoryConfirmations implements Store {
    private record AnalysisKey(UUID familyId, UUID analysisId) {}

    private final Map<RequestKey, Replay> replays = new HashMap<>();
    private final SequencedMap<AnalysisKey, Stored> saved = new LinkedHashMap<>();
    private final Map<UUID, Stored> latest = new HashMap<>();

    @Override
    public synchronized Optional<Replay> findReplay(RequestKey key) {
        return Optional.ofNullable(replays.get(key));
    }

    @Override
    public synchronized Optional<Stored> find(UUID familyId, UUID analysisId) {
        return Optional.ofNullable(saved.get(new AnalysisKey(familyId, analysisId)));
    }

    @Override
    public synchronized Optional<Stored> newestMatching(UUID familyId, Predicate<Stored> allowed) {
        return saved.reversed().values().stream()
                .filter(stored -> stored.analysis().familyId().equals(familyId) && allowed.test(stored))
                .sorted(Comparator.comparing((Stored stored) -> stored.analysis().confirmedAt()).reversed())
                .findFirst();
    }

    @Override
    public synchronized Stored confirm(RequestKey key, Intent intent, Function<SaveContext, Stored> transaction) {
        var replay = replays.get(key);
        var analysisKey = new AnalysisKey(key.familyId(), intent.analysisId());
        var result = transaction.apply(new SaveContext(replay, saved.containsKey(analysisKey), latest.get(key.familyId())));
        if (replay == null) {
            saved.put(analysisKey, result);
            latest.put(key.familyId(), result);
            replays.put(key, new Replay(intent, result));
        }
        return result;
    }
}
