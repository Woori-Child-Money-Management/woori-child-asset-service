package com.woori.childasset.householdfinance.analysis;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import com.woori.childasset.householdfinance.analysis.AnalysisDraft.Category;
import com.woori.childasset.householdfinance.analysis.AnalysisDraft.Classification;
import com.woori.childasset.householdfinance.analysis.AnalysisDraft.DecisionMode;
import com.woori.childasset.householdfinance.analysis.AnalysisDraft.ScopeSummary;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AnalysisFailure;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.FailureCode;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.RequestKey;
import com.woori.childasset.householdfinance.analysis.FinanceMonthlyQueryService.Publication;
import com.woori.childasset.householdfinance.analysis.TransactionPreprocessor.SourceRef;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Grant;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Availability;

public final class FinanceAnalysisConfirmation {
    private FinanceAnalysisConfirmation() {}

    public enum Action { INCLUDE, EXCLUDE }
    public record Selection(UUID groupId, Action action) {}

    public record Intent(UUID analysisId, int expectedDraftVersion, Map<UUID, Action> decisions,
                         boolean excludeRemainingReviewRequired) {
        public Intent {
            decisions = Map.copyOf(decisions);
        }

        public static Intent of(UUID analysisId, int version, List<Selection> input, boolean excludeRemaining) {
            if (version < 1 || input == null) {
                throw new AnalysisFailure(FailureCode.INVALID_INPUT);
            }
            var decisions = new HashMap<UUID, Action>();
            for (var selection : input) {
                if (selection == null || selection.groupId() == null || selection.action() == null
                        || decisions.putIfAbsent(selection.groupId(), selection.action()) != null) {
                    throw new AnalysisFailure(FailureCode.INVALID_INPUT);
                }
            }
            return new Intent(analysisId, version, decisions, excludeRemaining);
        }
    }

    public record ConfirmedAnalysis(UUID analysisId, UUID familyId, String status, Availability availabilityCode,
                                    List<YearMonth> analysisMonths, ScopeSummary scopeSummary, long monthlyAvgIncomeKrw,
                                    long monthlyAvgFixedExpenseKrw, long monthlyAvailableKrw, Instant confirmedAt,
                                    Comparison comparison) {
        ConfirmedAnalysis withoutComparison() {
            return new ConfirmedAnalysis(analysisId, familyId, status, availabilityCode, analysisMonths, scopeSummary,
                    monthlyAvgIncomeKrw, monthlyAvgFixedExpenseKrw, monthlyAvailableKrw, confirmedAt, null);
        }
    }
    public record Comparison(UUID previousAnalysisId, long monthlyAvgIncomeDeltaKrw,
                             long monthlyAvgFixedExpenseDeltaKrw, long monthlyAvailableDeltaKrw) {}
    public record AppliedDecision(SourceRef source, YearMonth month, Category category, boolean included,
                                  long appliedAmountKrw, String reasonCode) {}
    public record Stored(ConfirmedAnalysis analysis, boolean initialBaseline, UUID confirmedBy, String scopeVersion,
                         Set<Grant> scope, List<AppliedDecision> decisions, Publication monthlyValues) {}

    public record Replay(Intent intent, Stored stored) {
        Stored requireSameIntent(Intent requested) {
            if (!intent.equals(requested)) {
                throw new AnalysisFailure(FailureCode.IDEMPOTENCY_CONFLICT);
            }
            return stored;
        }
    }

    public record SaveContext(Replay replay, boolean alreadyConfirmed, Stored previous) {}

    public interface Store {
        Optional<Replay> findReplay(RequestKey key);

        Optional<Stored> find(UUID familyId, UUID analysisId);

        // Apply the sharing filter before selecting the most recent confirmed analysis in the family.
        Optional<Stored> newestMatching(UUID familyId, Predicate<Stored> allowed);

        // Serialize writes for the family. Persist the result, decisions and replay together with the initial baseline
        // and monthly values, upserting each month by family, scope key and month.
        Stored confirm(RequestKey key, Intent intent, Function<SaveContext, Stored> transaction);
    }

    record Calculated(long income, long expenses, long available, List<AppliedDecision> decisions) {}

    static Calculated calculate(AnalysisDraft draft, Intent intent, Set<Grant> allowedDetails) {
        if (draft.warnings().contains("DATA_CONFLICT")
                || draft.reviewGroups().stream().anyMatch(group -> group.reasonCodes().contains("DATA_CONFLICT"))) {
            throw new AnalysisFailure(FailureCode.DATA_CONFLICT);
        }
        var groups = draft.reviewGroups().stream()
                .collect(Collectors.toMap(AnalysisDraft.ReviewGroup::groupId, Function.identity()));
        if (!groups.keySet().containsAll(intent.decisions().keySet())) {
            throw new AnalysisFailure(FailureCode.INVALID_INPUT);
        }
        var entries = new HashMap<SourceRef, TransactionPreprocessor.Entry>();
        draft.entries().forEach(entry -> entries.put(entry.source(), entry));
        var decisions = new ArrayList<AppliedDecision>();
        BigDecimal income = BigDecimal.ZERO;
        BigDecimal expenses = BigDecimal.ZERO;
        boolean incomplete = false;
        for (var membership : draft.memberships()) {
            var group = groups.get(membership.groupId());
            if (group == null) {
                throw new AnalysisFailure(FailureCode.DATA_CONFLICT);
            }
            Action selection = intent.decisions().get(group.groupId());
            validateSelection(group, selection, membership, allowedDetails);
            incomplete |= group.classification() == Classification.REVIEW_REQUIRED && selection == null
                    && !intent.excludeRemainingReviewRequired();
            boolean include = selection == Action.INCLUDE
                    || (selection == null && group.classification() == Classification.INCLUDED);
            String reason = selection != null ? "GUARDIAN_CONFIRMED"
                    : group.classification() == Classification.REVIEW_REQUIRED ? "BULK_EXCLUDED" : group.reasonCodes().getFirst();
            for (var item : membership.items()) {
                var entry = entries.remove(item.source());
                if (entry == null || !draft.analysisMonths().contains(entry.month()) || (include && entry.amount() == null)) {
                    throw new AnalysisFailure(FailureCode.DATA_CONFLICT);
                }
                long applied = include ? entry.amount() : 0L;
                decisions.add(new AppliedDecision(item.source(), entry.month(), entry.category(), include, applied, reason));
                if (entry.category() == Category.INCOME) {
                    income = income.add(BigDecimal.valueOf(applied));
                } else {
                    expenses = expenses.add(BigDecimal.valueOf(applied));
                }
            }
        }
        if (!entries.isEmpty() || draft.analysisMonths().isEmpty()) {
            throw new AnalysisFailure(FailureCode.DATA_CONFLICT);
        }
        if (incomplete) {
            throw new AnalysisFailure(FailureCode.REVIEW_INCOMPLETE);
        }
        try {
            var count = BigDecimal.valueOf(draft.analysisMonths().size());
            long averageIncome = income.divide(count, 0, RoundingMode.HALF_UP).longValueExact();
            long averageExpenses = expenses.divide(count, 0, RoundingMode.HALF_UP).longValueExact();
            return new Calculated(averageIncome, averageExpenses, Math.subtractExact(averageIncome, averageExpenses),
                    List.copyOf(decisions));
        } catch (ArithmeticException exception) {
            throw new AnalysisFailure(FailureCode.DATA_CONFLICT);
        }
    }

    private static void validateSelection(AnalysisDraft.ReviewGroup group, Action action,
                                          AnalysisDraft.GroupMembership membership, Set<Grant> allowedDetails) {
        if (action == null) {
            return;
        }
        if (group.decisionMode() == DecisionMode.LOCKED || group.decisionMode() == DecisionMode.RELEASE_TRANSFER
                || (group.decisionMode() == DecisionMode.EXCLUDE_ONLY && action == Action.INCLUDE)) {
            throw new AnalysisFailure(FailureCode.INVALID_INPUT);
        }
        if (membership.items().stream().anyMatch(
                item -> allowedDetails.stream().noneMatch(grant -> FinanceAnalysisService.covers(grant, item.source())))) {
            throw new AnalysisFailure(FailureCode.FORBIDDEN);
        }
    }

    static Stored complete(AnalysisDraft draft, Calculated calculated, UUID actorId, String scopeVersion,
                           Instant now, Stored previous) {
        var scope = draft.collection().quality().stream().map(quality -> quality.scope()).collect(Collectors.toUnmodifiableSet());
        var comparison = compare(draft, calculated, scopeVersion, scope, previous);
        var analysis = new ConfirmedAnalysis(draft.analysisId(), draft.familyId(), "CONFIRMED", draft.availabilityCode(),
                draft.analysisMonths(), draft.scopeSummary(), calculated.income(), calculated.expenses(),
                calculated.available(), now, comparison);
        boolean first = previous == null;
        var monthly = FinanceMonthlyQueryService.prepare(analysis, scopeVersion, scope, calculated.decisions(), first);
        return new Stored(analysis, first, actorId, scopeVersion, scope, calculated.decisions(), monthly);
    }

    private static Comparison compare(AnalysisDraft current, Calculated values, String scopeVersion, Set<Grant> scope,
                                      Stored previous) {
        if (previous == null || !previous.scopeVersion().equals(scopeVersion) || !previous.scope().equals(scope)) {
            return null;
        }
        var prior = previous.analysis();
        if (prior.analysisMonths().size() != current.analysisMonths().size()
                || !current.analysisMonths().getLast().isAfter(prior.analysisMonths().getLast())) {
            return null;
        }
        try {
            return new Comparison(prior.analysisId(), Math.subtractExact(values.income(), prior.monthlyAvgIncomeKrw()),
                    Math.subtractExact(values.expenses(), prior.monthlyAvgFixedExpenseKrw()),
                    Math.subtractExact(values.available(), prior.monthlyAvailableKrw()));
        } catch (ArithmeticException exception) {
            throw new AnalysisFailure(FailureCode.DATA_CONFLICT);
        }
    }
}
