package com.woori.childasset.householdfinance.analysis;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;

import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.Stored;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AccessSnapshot;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AnalysisFailure;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.Draft;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.DraftStore;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.FailureCode;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.Outcome;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.RequestKey;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.StoredDraft;

/** Keeps raw review data transient. Confirmed results and H05 replays use the database. */
final class EphemeralAnalysisDrafts implements DraftStore, AutoCloseable {
    private static final Duration TTL = Duration.ofMinutes(30);
    private static final Duration EXPIRED_ID_RETENTION = Duration.ofMinutes(30);

    private final Clock clock;
    private final ScheduledExecutorService cleanup;
    private final AtomicLong nextSweep = new AtomicLong();
    private final ConcurrentHashMap<RequestKey, Replay> requests = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<DraftKey, StoredDraft> drafts = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<DraftKey, Instant> expiredIds = new ConcurrentHashMap<>();

    EphemeralAnalysisDrafts(Clock clock) {
        this.clock = clock;
        this.cleanup = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().daemon().name("finance-draft-cleanup").factory());
        cleanup.scheduleWithFixedDelay(this::sweepExpired, 60, 60, TimeUnit.SECONDS);
    }

    @Override
    public void close() {
        cleanup.shutdownNow();
        requests.clear();
        drafts.clear();
        expiredIds.clear();
    }

    @Override
    public Outcome getOrCreate(RequestKey key, AccessSnapshot access, boolean emptyBody, Supplier<Outcome> create) {
        sweepExpired();
        var replay = requests.compute(key, (ignored, current) -> {
            boolean expired = current != null && expired(current.expiresAt());
            if (!emptyBody) {
                throw new AnalysisFailure(current == null || expired
                        ? FailureCode.INVALID_INPUT : FailureCode.IDEMPOTENCY_CONFLICT);
            }
            if (current != null && !expired) {
                if (!current.accessVersion().equals(access.version())) {
                    throw new AnalysisFailure(FailureCode.STALE_CONTEXT);
                }
                return current;
            }
            var result = create.get();
            var expiresAt = clock.instant().plus(TTL);
            if (result instanceof Draft draft) {
                var id = draft.analysis().analysisId();
                drafts.put(new DraftKey(key.familyId(), id), new StoredDraft(draft.analysis(), access.version(), expiresAt));
                return new Replay(access.version(), id, null, expiresAt);
            }
            return new Replay(access.version(), null, result, expiresAt);
        });
        if (replay.analysisId() == null) {
            return replay.unavailable();
        }
        var current = find(key.familyId(), replay.analysisId())
                .orElseThrow(() -> new AnalysisFailure(FailureCode.DRAFT_EXPIRED));
        return new Draft(current.analysis());
    }

    @Override
    public Optional<StoredDraft> find(UUID family, UUID analysis) {
        var key = new DraftKey(family, analysis);
        var stored = drafts.get(key);
        if ((stored != null && expired(stored.expiresAt())) || expiredIds.containsKey(key)) {
            throw new AnalysisFailure(FailureCode.DRAFT_EXPIRED);
        }
        return Optional.ofNullable(stored);
    }

    @Override
    public AnalysisDraft update(UUID family, UUID analysis, Function<StoredDraft, AnalysisDraft> change) {
        return drafts.compute(new DraftKey(family, analysis), (key, current) -> {
            requireFresh(key, current);
            var edited = change.apply(current);
            requireFresh(key, current);
            return new StoredDraft(edited, current.scopeVersion(), current.expiresAt());
        }).analysis();
    }

    @Override
    public Stored withCurrent(UUID family, UUID analysis, Function<StoredDraft, Stored> operation) {
        var result = new AtomicReference<Stored>();
        drafts.compute(new DraftKey(family, analysis), (key, current) -> {
            requireFresh(key, current);
            result.set(operation.apply(current));
            return current;
        });
        return result.get();
    }

    private void requireFresh(DraftKey key, StoredDraft current) {
        if (current == null) {
            throw new AnalysisFailure(expiredIds.containsKey(key) ? FailureCode.DRAFT_EXPIRED : FailureCode.NOT_FOUND);
        }
        if (expired(current.expiresAt())) {
            throw new AnalysisFailure(FailureCode.DRAFT_EXPIRED);
        }
    }

    private boolean expired(Instant expiry) {
        return !clock.instant().isBefore(expiry);
    }

    private void sweepExpired() {
        var now = clock.instant();
        long scheduled = nextSweep.get();
        if (now.toEpochMilli() < scheduled || !nextSweep.compareAndSet(scheduled, now.plusSeconds(60).toEpochMilli())) {
            return;
        }
        requests.entrySet().removeIf(entry -> expired(entry.getValue().expiresAt()));
        expiredIds.entrySet().removeIf(entry -> expired(entry.getValue()));
        drafts.forEach((key, value) -> {
            if (expired(value.expiresAt())) {
                drafts.computeIfPresent(key, (ignored, current) -> {
                    if (!expired(current.expiresAt())) {
                        return current;
                    }
                    expiredIds.put(key, now.plus(EXPIRED_ID_RETENTION));
                    return null;
                });
            }
        });
    }

    private record DraftKey(UUID familyId, UUID analysisId) {}
    private record Replay(String accessVersion, UUID analysisId, Outcome unavailable, Instant expiresAt) {}
}
