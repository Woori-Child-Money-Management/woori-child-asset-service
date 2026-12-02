package com.woori.childasset.householdfinance.analysis;

import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import com.woori.childasset.householdfinance.analysis.AnalysisDraft.ScopeSummary;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Availability;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Reason;

public final class FinanceAnalysisService {
    private final FinanceCollectionService collector;
    private final Access access;
    private final DraftStore store;
    private final ConfirmedLookup confirmed;
    private final TransactionPreprocessor preprocessor = new TransactionPreprocessor();
    private final TransactionClassifier classifier = new TransactionClassifier();

    public FinanceAnalysisService(FinanceCollectionService collector, Access access, DraftStore store,
                                  ConfirmedLookup confirmed) {
        this.collector = collector;
        this.access = access;
        this.store = store;
        this.confirmed = confirmed;
    }

    public Outcome start(UUID actorId, UUID familyId, UUID idempotencyKey, boolean emptyBody) {
        var current = access.requireStart(actorId, familyId);
        var outcome = store.getOrCreate(new RequestKey(actorId, familyId, idempotencyKey), current, emptyBody, () -> {
            var collected = collector.collect(actorId, familyId);
            requireSameAccess(actorId, familyId, current);
            if (collected.availability() == Availability.UNAVAILABLE) {
                var next = collected.reason() == Reason.NO_CONSENT ? NextAction.REQUEST_CONSENT : NextAction.RETRY_ANALYSIS;
                return new Unavailable(collected.reason(), collected.commonMonths(), null, next);
            }
            var participating = collected.quality().stream()
                    .filter(row -> row.month() != null && collected.commonMonths().contains(row.month()))
                    .map(row -> row.scope().subjectKey()).distinct().count();
            var scope = new ScopeSummary(Math.toIntExact(participating),
                    participating < current.activeGuardianCount() || current.restrictedCollectionScope());
            var items = preprocessor.prepare(collected, current.guardianNames());
            var review = classifier.classify(items, current.visibleLabelSubjects());
            return new Draft(new AnalysisDraft(UUID.randomUUID(), familyId, collected.availability(),
                    collected.commonMonths(), scope, review.groups(), review.warnings(), collected, review.memberships()));
        });
        requireSameAccess(actorId, familyId, current);
        if (outcome instanceof Unavailable unavailable) {
            return confirmed.latestAccessible(actorId, familyId)
                    .map(latest -> new Unavailable(unavailable.reasonCode(), unavailable.analysisMonths(), latest,
                            NextAction.USE_LATEST_CONFIRMED))
                    .orElse(unavailable);
        }
        return outcome;
    }

    private void requireSameAccess(UUID actorId, UUID familyId, AccessSnapshot expected) {
        if (!expected.equals(access.requireStart(actorId, familyId))) {
            throw new AnalysisFailure(FailureCode.STALE_CONTEXT);
        }
    }

    @FunctionalInterface
    public interface Access {
        // Verify membership and permission to review the analysis summary. Use a version covering
        // the current collection consent, collection scope and result sharing grants.
        AccessSnapshot requireStart(UUID actorId, UUID familyId);
    }

    public record AccessSnapshot(String version, int activeGuardianCount, boolean restrictedCollectionScope,
                                 Set<String> visibleLabelSubjects, Map<String, String> guardianNames) {
        public AccessSnapshot {
            visibleLabelSubjects = Set.copyOf(visibleLabelSubjects);
            guardianNames = Map.copyOf(guardianNames);
        }
    }

    public record RequestKey(UUID actorId, UUID familyId, UUID idempotencyKey) {}

    @FunctionalInterface
    public interface DraftStore {
        // Atomically create or return the outcome for this key. Reject replays with obsolete access
        // and do not cache exceptions. Implementations own draft and replay expiration.
        Outcome getOrCreate(RequestKey key, AccessSnapshot access, boolean emptyBody, Supplier<Outcome> create);
    }

    @FunctionalInterface
    public interface ConfirmedLookup {
        Optional<UUID> latestAccessible(UUID actorId, UUID familyId);
    }

    public sealed interface Outcome permits Draft, Unavailable {}
    public record Draft(AnalysisDraft analysis) implements Outcome {}
    public record Unavailable(Reason reasonCode, List<YearMonth> analysisMonths,
                              UUID latestAccessibleAnalysisId, NextAction nextAction) implements Outcome {}
    public enum NextAction { REQUEST_CONSENT, RETRY_ANALYSIS, USE_LATEST_CONFIRMED }
    public enum FailureCode { FORBIDDEN, UPSTREAM_UNAVAILABLE, STALE_CONTEXT, IDEMPOTENCY_CONFLICT, INVALID_INPUT }

    public static final class AnalysisFailure extends RuntimeException {
        private final FailureCode code;

        public AnalysisFailure(FailureCode code) {
            super(code.name());
            this.code = code;
        }

        public FailureCode code() {
            return code;
        }
    }
}
