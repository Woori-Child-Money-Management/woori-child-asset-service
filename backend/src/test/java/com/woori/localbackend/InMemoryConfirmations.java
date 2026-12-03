package com.woori.localbackend;

import java.time.YearMonth;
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
import com.woori.childasset.householdfinance.analysis.FinanceMonthlyQueryService;
import com.woori.childasset.householdfinance.analysis.FinanceMonthlyQueryService.Baseline;
import com.woori.childasset.householdfinance.analysis.FinanceMonthlyQueryService.Committed;
import com.woori.childasset.householdfinance.analysis.FinanceMonthlyQueryService.ConfirmedMonth;

final class InMemoryConfirmations implements Store, FinanceMonthlyQueryService.Store {
    private record AnalysisKey(UUID familyId, UUID analysisId) {}
    private record ScopeMonth(UUID familyId, String scopeKey, YearMonth month) {}

    private final Map<RequestKey, Replay> replays = new HashMap<>();
    private final SequencedMap<AnalysisKey, Stored> saved = new LinkedHashMap<>();
    private final Map<UUID, Stored> latest = new HashMap<>();
    private final Map<UUID, Baseline> baselines = new HashMap<>();
    private final Map<ScopeMonth, ConfirmedMonth> months = new HashMap<>();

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
            var monthly = result.monthlyValues();
            saved.put(analysisKey, result);
            latest.put(key.familyId(), result);
            replays.put(key, new Replay(intent, result));
            if (monthly.baseline() != null) {
                baselines.putIfAbsent(key.familyId(), monthly.baseline());
            }
            monthly.months().forEach(row -> months.put(new ScopeMonth(key.familyId(), monthly.scopeKey(), row.month()), row));
        }
        return result;
    }

    @Override
    public synchronized Committed readCommitted(UUID familyId, String requestedScopeKey, YearMonth from, YearMonth to) {
        var baseline = baselines.get(familyId);
        var scope = requestedScopeKey == null && baseline != null ? baseline.scopeKey() : requestedScopeKey;
        var selected = new HashMap<YearMonth, ConfirmedMonth>();
        for (YearMonth month = from; ; month = month.plusMonths(1)) {
            var row = months.get(new ScopeMonth(familyId, scope, month));
            if (row != null) {
                selected.put(month, row);
            }
            if (month.equals(to)) {
                break;
            }
        }
        return new Committed(baseline, Map.copyOf(selected));
    }
}
