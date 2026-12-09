package com.woori.childasset.householdfinance.analysis;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import com.woori.childasset.householdfinance.analysis.AnalysisDraft.Category;
import com.woori.childasset.householdfinance.analysis.AnalysisDraft.Classification;
import com.woori.childasset.householdfinance.analysis.AnalysisDraft.DecisionMode;
import com.woori.childasset.householdfinance.analysis.AnalysisDraft.ScopeSummary;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.ConfirmedAnalysis;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.Intent;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.Store;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.Stored;
import com.woori.childasset.householdfinance.analysis.TransactionPreprocessor.Entry;
import com.woori.childasset.householdfinance.analysis.TransactionPreprocessor.SourceRef;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Grant;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Sector;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Availability;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Reason;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Result;

public final class FinanceAnalysisService {
    private final BiFunction<UUID, UUID, Result> collect;
    private final Access access;
    private final DraftStore store;
    private final Store confirmations;
    private final Clock clock;
    private final TransactionPreprocessor preprocessor = new TransactionPreprocessor();
    private final TransactionClassifier classifier = new TransactionClassifier();
    private final ReviewTransactionReader transactionReader = new ReviewTransactionReader();

    public FinanceAnalysisService(BiFunction<UUID, UUID, Result> collect, Access access, DraftStore store,
                                  Store confirmations, Clock clock) {
        this.collect = collect;
        this.access = access;
        this.store = store;
        this.confirmations = confirmations;
        this.clock = clock;
    }

    public Outcome start(UUID actorId, UUID familyId, UUID idempotencyKey, boolean emptyBody) {
        var current = access.requireStart(actorId, familyId);
        var outcome = store.getOrCreate(new RequestKey(actorId, familyId, idempotencyKey), current, emptyBody, () -> {
            var collected = collect.apply(actorId, familyId);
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
            var review = classify(items);
            return new Draft(new AnalysisDraft(UUID.randomUUID(), familyId, 1, collected.availability(),
                    collected.commonMonths(), scope, review.groups(), review.warnings(),
                    ReviewTransactionReader.snapshot(collected, items), review.memberships(), items));
        });
        requireSameAccess(actorId, familyId, current);
        if (outcome instanceof Unavailable unavailable) {
            return latestConfirmed(actorId, familyId)
                    .map(latest -> new Unavailable(unavailable.reasonCode(), unavailable.analysisMonths(), latest.analysisId(),
                            NextAction.USE_LATEST_CONFIRMED))
                    .orElse(unavailable);
        }
        var draft = (Draft) outcome;
        return visibleDraft(actorId, familyId, draft.analysis(), current);
    }

    public Draft readDraft(UUID actorId, UUID familyId, UUID analysisId) {
        var current = access.requireDraftRead(actorId, familyId);
        var draft = findDraft(familyId, analysisId, current.version());
        return visibleDraft(actorId, familyId, draft, current);
    }

    private Draft visibleDraft(UUID actorId, UUID familyId, AnalysisDraft draft, AccessSnapshot current) {
        var shared = confirmedReadScope(actorId, familyId);
        var includedGroups = draft.reviewGroups().stream()
                .filter(group -> group.classification() == Classification.INCLUDED)
                .map(AnalysisDraft.ReviewGroup::groupId).collect(Collectors.toSet());
        var includedSources = draft.memberships().stream()
                .filter(group -> includedGroups.contains(group.groupId()))
                .flatMap(group -> group.items().stream()).map(AnalysisDraft.ReviewItem::source)
                .collect(Collectors.toSet());
        long income = 0;
        long fixedExpense = 0;
        for (var entry : draft.entries()) {
            if (entry.amount() == null || !includedSources.contains(entry.source())
                    || shared.stream().noneMatch(grant -> covers(grant, entry.source()))) {
                continue;
            }
            if (entry.category() == Category.INCOME) {
                income = Math.addExact(income, entry.amount());
            } else {
                fixedExpense = Math.addExact(fixedExpense, entry.amount());
            }
        }
        boolean summaryOnly = shared.stream()
                .anyMatch(grant -> !current.visibleLabelSubjects().contains(grant.subjectKey()));
        requireSameDraftAccess(actorId, familyId, current);
        return new Draft(draft.restrictLabels(current.visibleLabelSubjects()),
                new DraftPreview(income, fixedExpense, summaryOnly));
    }

    public Optional<ConfirmedAnalysis> readConfirmed(UUID actorId, UUID familyId, UUID analysisId) {
        var shared = confirmedReadScope(actorId, familyId);
        var result = confirmations.find(familyId, analysisId).map(stored -> {
            if (!canView(stored, shared)) {
                throw new AnalysisFailure(FailureCode.NOT_FOUND);
            }
            return visibleConfirmation(stored, shared);
        });
        requireSameConfirmedReadScope(actorId, familyId, shared);
        return result;
    }

    public Optional<ConfirmedAnalysis> latestConfirmed(UUID actorId, UUID familyId) {
        var shared = confirmedReadScope(actorId, familyId);
        var result = confirmations.newestMatching(familyId, stored -> canView(stored, shared))
                .map(stored -> visibleConfirmation(stored, shared));
        requireSameConfirmedReadScope(actorId, familyId, shared);
        return result;
    }

    private Set<Grant> confirmedReadScope(UUID actorId, UUID familyId) {
        return Set.copyOf(access.requireConfirmedRead(actorId, familyId));
    }

    private void requireSameConfirmedReadScope(UUID actorId, UUID familyId, Set<Grant> expected) {
        if (!expected.equals(confirmedReadScope(actorId, familyId))) {
            throw new AnalysisFailure(FailureCode.STALE_CONTEXT);
        }
    }

    private static boolean canView(Stored stored, Set<Grant> shared) {
        return !stored.scope().isEmpty() && stored.scope().stream().allMatch(required -> {
            var allowedKeys = shared.stream()
                    .filter(grant -> grant.subjectKey().equals(required.subjectKey())
                            && grant.institutionCode().equals(required.institutionCode()) && grant.sector() == required.sector())
                    .flatMap(grant -> grant.allowedKeys().stream()).collect(Collectors.toSet());
            return !allowedKeys.isEmpty() && allowedKeys.containsAll(required.allowedKeys());
        });
    }

    private ConfirmedAnalysis visibleConfirmation(Stored stored, Set<Grant> shared) {
        var analysis = stored.analysis();
        if (analysis.comparison() != null && confirmations.find(analysis.familyId(), analysis.comparison().previousAnalysisId())
                .filter(previous -> canView(previous, shared)).isEmpty()) {
            return analysis.withoutComparison();
        }
        return analysis;
    }

    public ConfirmedAnalysis confirm(UUID actorId, UUID familyId, UUID idempotencyKey, Intent intent) {
        var current = access.requireConfirm(actorId, familyId);
        var key = new RequestKey(actorId, familyId, idempotencyKey);
        var priorReplay = confirmations.findReplay(key);
        if (priorReplay.isPresent()) {
            var saved = priorReplay.get().requireSameIntent(intent);
            requireConfirmationAccess(actorId, familyId, current, saved.scopeVersion());
            return saved.analysis();
        }
        var details = Set.copyOf(access.requireTransactionRead(actorId, familyId));
        return store.withCurrent(familyId, intent.analysisId(), stored ->
                confirmations.confirm(key, intent, state -> {
                    if (state.replay() != null) {
                        var saved = state.replay().requireSameIntent(intent);
                        requireConfirmationAccess(actorId, familyId, current, saved.scopeVersion());
                        return saved;
                    }
                    if (state.alreadyConfirmed()) {
                        throw new AnalysisFailure(FailureCode.REVISION_CONFLICT);
                    }
                    requireScope(stored, current.version());
                    var draft = stored.analysis();
                    if (draft.draftVersion() != intent.expectedDraftVersion()) {
                        throw new AnalysisFailure(FailureCode.REVISION_CONFLICT);
                    }
                    var calculation = FinanceAnalysisConfirmation.calculate(draft, intent, details);
                    var completed = FinanceAnalysisConfirmation.complete(draft, calculation, actorId, current.version(),
                            clock.instant(), state.previous());
                    requireConfirmationAccess(actorId, familyId, current, stored.scopeVersion());
                    if (!details.equals(access.requireTransactionRead(actorId, familyId))) {
                        throw new AnalysisFailure(FailureCode.STALE_CONTEXT);
                    }
                    if (!clock.instant().isBefore(stored.expiresAt())) {
                        throw new AnalysisFailure(FailureCode.DRAFT_EXPIRED);
                    }
                    return completed;
                })).analysis();
    }

    private void requireConfirmationAccess(UUID actorId, UUID familyId, AccessSnapshot expected, String scopeVersion) {
        requireScopeVersion(scopeVersion, expected.version());
        if (!expected.equals(access.requireConfirm(actorId, familyId))) {
            throw new AnalysisFailure(FailureCode.STALE_CONTEXT);
        }
    }

    public ReviewTransactionPage readReviewTransactions(UUID actorId, UUID familyId, UUID analysisId, UUID groupId,
                                                        UUID cursor, int limit) {
        if (limit < 1 || limit > 100) {
            throw new AnalysisFailure(FailureCode.INVALID_INPUT);
        }
        var current = access.requireDraftRead(actorId, familyId);
        var allowed = Set.copyOf(access.requireTransactionRead(actorId, familyId));
        var draft = findDraft(familyId, analysisId, current.version());
        var membership = draft.memberships().stream().filter(group -> group.groupId().equals(groupId)).findFirst()
                .orElseThrow(() -> new AnalysisFailure(FailureCode.NOT_FOUND));
        var visible = membership.items().stream()
                .filter(item -> allowed.stream().anyMatch(grant -> covers(grant, item.source()))).toList();
        if (visible.isEmpty()) {
            throw new AnalysisFailure(FailureCode.FORBIDDEN);
        }
        var reasons = draft.reviewGroups().stream().filter(group -> group.groupId().equals(groupId)).findFirst()
                .orElseThrow(() -> new AnalysisFailure(FailureCode.UPSTREAM_UNAVAILABLE)).reasonCodes();
        var page = transactionReader.page(draft.sourceSnapshot(), visible, reasons, cursor, limit);
        requireSameDraftAccess(actorId, familyId, current);
        if (!allowed.equals(access.requireTransactionRead(actorId, familyId))) {
            throw new AnalysisFailure(FailureCode.STALE_CONTEXT);
        }
        return page;
    }

    public Draft releaseTransfer(UUID actorId, UUID familyId, UUID analysisId, UUID transferId,
                                         int expectedVersion) {
        var current = access.requireTransferRelease(actorId, familyId);
        var allowed = Set.copyOf(access.requireTransactionRead(actorId, familyId));
        var updated = store.update(familyId, analysisId, stored -> {
            requireScope(stored, current.version());
            requireUnconfirmed(familyId, analysisId);
            var draft = stored.analysis();
            if (draft.draftVersion() != expectedVersion) {
                throw new AnalysisFailure(FailureCode.REVISION_CONFLICT);
            }
            var sides = draft.entries().stream().filter(entry -> matchesTransfer(entry, transferId)).toList();
            if (sides.isEmpty()) {
                throw new AnalysisFailure(FailureCode.NOT_FOUND);
            }
            if (sides.size() != 2 || sides.getFirst().category() == sides.getLast().category()
                    || sides.stream().anyMatch(entry -> entry.source().source() != TransactionPreprocessor.Source.BANK)) {
                throw new AnalysisFailure(FailureCode.UPSTREAM_UNAVAILABLE);
            }
            if (sides.stream().anyMatch(entry -> allowed.stream().noneMatch(grant -> covers(grant, entry.source())))) {
                throw new AnalysisFailure(FailureCode.FORBIDDEN);
            }
            var entries = draft.entries().stream().map(entry ->
                    matchesTransfer(entry, transferId) ? entry.releaseTransfer() : entry).toList();
            var review = classify(entries);
            var warnings = new ArrayList<>(review.warnings());
            warnings.add("REVIEW_SELECTIONS_RESET");
            if (!current.equals(access.requireTransferRelease(actorId, familyId))
                    || !allowed.equals(access.requireTransactionRead(actorId, familyId))) {
                throw new AnalysisFailure(FailureCode.STALE_CONTEXT);
            }
            return new AnalysisDraft(draft.analysisId(), draft.familyId(), draft.draftVersion() + 1,
                    draft.availabilityCode(), draft.analysisMonths(), draft.scopeSummary(), review.groups(),
                    List.copyOf(warnings), draft.sourceSnapshot(), review.memberships(), entries);
        });
        return visibleDraft(actorId, familyId, updated, current);
    }

    private TransactionClassifier.Review classify(List<Entry> entries) {
        var analyzedSubjects = entries.stream().map(item -> item.source().subject()).collect(Collectors.toSet());
        return classifier.classify(entries, analyzedSubjects);
    }

    private static boolean matchesTransfer(Entry entry, UUID transferId) {
        return entry.mark() != null && entry.mark().mode() == DecisionMode.RELEASE_TRANSFER
                && transferId.equals(entry.mark().transferId());
    }

    static boolean covers(Grant grant, SourceRef source) {
        var sector = source.source() == TransactionPreprocessor.Source.BANK ? Sector.BANK : Sector.CARD;
        return grant.sector() == sector && grant.subjectKey().equals(source.subject())
                && grant.institutionCode().equals(source.institution()) && grant.allowedKeys().contains(source.resource());
    }

    private AnalysisDraft findDraft(UUID familyId, UUID analysisId, String currentScopeVersion) {
        requireUnconfirmed(familyId, analysisId);
        var stored = store.find(familyId, analysisId)
                .orElseThrow(() -> new AnalysisFailure(FailureCode.NOT_FOUND));
        requireScope(stored, currentScopeVersion);
        return stored.analysis();
    }

    private static void requireScope(StoredDraft stored, String currentScopeVersion) {
        requireScopeVersion(stored.scopeVersion(), currentScopeVersion);
    }

    private static void requireScopeVersion(String storedScopeVersion, String currentScopeVersion) {
        if (!storedScopeVersion.equals(currentScopeVersion)) {
            throw new AnalysisFailure(FailureCode.STALE_CONTEXT);
        }
    }

    private void requireUnconfirmed(UUID familyId, UUID analysisId) {
        if (confirmations.find(familyId, analysisId).isPresent()) {
            throw new AnalysisFailure(FailureCode.REVISION_CONFLICT);
        }
    }

    private void requireSameDraftAccess(UUID actorId, UUID familyId, AccessSnapshot expected) {
        if (!expected.equals(access.requireDraftRead(actorId, familyId))) {
            throw new AnalysisFailure(FailureCode.STALE_CONTEXT);
        }
    }

    private void requireSameAccess(UUID actorId, UUID familyId, AccessSnapshot expected) {
        if (!expected.equals(access.requireStart(actorId, familyId))) {
            throw new AnalysisFailure(FailureCode.STALE_CONTEXT);
        }
    }

    public interface Access {
        // Verify the current family membership and the specific permission for each operation.
        AccessSnapshot requireStart(UUID actorId, UUID familyId);

        AccessSnapshot requireDraftRead(UUID actorId, UUID familyId);

        // Return grants for raw transaction details, independently of review-summary visibility.
        Set<Grant> requireTransactionRead(UUID actorId, UUID familyId);

        AccessSnapshot requireTransferRelease(UUID actorId, UUID familyId);

        AccessSnapshot requireConfirm(UUID actorId, UUID familyId);

        // Verify current family access and return only sources with valid consent and result-sharing permission.
        Set<Grant> requireConfirmedRead(UUID actorId, UUID familyId);
    }

    // Version the family's collection consent and scope. Viewer-specific sharing permissions are separate.
    public record AccessSnapshot(String version, int activeGuardianCount, boolean restrictedCollectionScope,
                                 Set<String> visibleLabelSubjects, Map<String, String> guardianNames) {
        public AccessSnapshot {
            visibleLabelSubjects = Set.copyOf(visibleLabelSubjects);
            guardianNames = Map.copyOf(guardianNames);
        }
    }

    public record RequestKey(UUID actorId, UUID familyId, UUID idempotencyKey) {}

    public interface DraftStore {
        // Atomically create or return the outcome for this key. Reject replays with obsolete access
        // and do not cache exceptions. Implementations own draft and replay expiration.
        Outcome getOrCreate(RequestKey key, AccessSnapshot access, boolean emptyBody, Supplier<Outcome> create);

        // Restrict lookup to the family and reject expired drafts.
        Optional<StoredDraft> find(UUID familyId, UUID analysisId);

        // Apply the mutation to the current, unexpired draft atomically.
        AnalysisDraft update(UUID familyId, UUID analysisId, Function<StoredDraft, AnalysisDraft> change);

        // Hold the draft lock while the confirmation transaction checks the latest version and commits.
        Stored withCurrent(UUID familyId, UUID analysisId, Function<StoredDraft, Stored> operation);
    }

    public record StoredDraft(AnalysisDraft analysis, String scopeVersion, Instant expiresAt) {}

    public record ReviewTransaction(UUID itemId, String sourceType, YearMonth attributionMonth,
                                    LocalDate transactionDate, String label, Long amountKrw, List<String> reasonCodes) {}

    public record ReviewTransactionPage(List<ReviewTransaction> items, UUID nextCursor) {}

    public sealed interface Outcome permits Draft, Unavailable {}
    public record DraftPreview(long autoIncomeTotalKrw, long autoFixedExpenseTotalKrw, boolean summaryOnly) {}
    public record Draft(AnalysisDraft analysis, DraftPreview preview) implements Outcome {
        public Draft(AnalysisDraft analysis) {
            this(analysis, null);
        }
    }
    public record Unavailable(Reason reasonCode, List<YearMonth> analysisMonths,
                              UUID latestAccessibleAnalysisId, NextAction nextAction) implements Outcome {}
    public enum NextAction { START_ANALYSIS, REQUEST_CONSENT, RETRY_ANALYSIS, USE_LATEST_CONFIRMED }
    public enum FailureCode {
        FORBIDDEN, UPSTREAM_UNAVAILABLE, STALE_CONTEXT, IDEMPOTENCY_CONFLICT, INVALID_INPUT, NOT_FOUND,
        DRAFT_EXPIRED, REVISION_CONFLICT, REVIEW_INCOMPLETE, DATA_CONFLICT, CONSENTS_PENDING
    }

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
