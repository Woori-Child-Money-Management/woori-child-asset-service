package com.woori.childasset.householdfinance.analysis;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.woori.childasset.householdfinance.analysis.AnalysisDraft.Category;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.AppliedDecision;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.ConfirmedAnalysis;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AnalysisFailure;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.FailureCode;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Grant;

/** Read interface for BE4. An adapter supplies committed data from the same store as H05. */
public final class FinanceMonthlyQueryService {
    private static final String CALCULATION_VERSION = "monthly-availability-v1";
    private static final int MAX_MONTHS = 120;

    private final Store store;
    private final ScopeAccess access;
    private final Clock clock;

    public FinanceMonthlyQueryService(Store store, ScopeAccess access, Clock clock) {
        this.store = store;
        this.access = access;
        this.clock = clock;
    }

    public Report read(UUID familyId, String requestedScopeKey, YearMonth from, YearMonth to) {
        if (from == null || to == null || to.isBefore(from) || ChronoUnit.MONTHS.between(from, to) >= MAX_MONTHS
                || (requestedScopeKey != null && !requestedScopeKey.matches("[0-9a-f]{64}"))) {
            throw new IllegalArgumentException("Invalid month range or scope key");
        }
        var committed = store.readCommitted(familyId, requestedScopeKey, from, to);
        var baseline = committed.baseline();
        String scopeKey = requestedScopeKey == null && baseline != null ? baseline.scopeKey() : requestedScopeKey;
        if (scopeKey != null && !access.canRead(familyId, scopeKey)) {
            throw new AnalysisFailure(FailureCode.FORBIDDEN);
        }
        if (baseline != null && !baseline.scopeKey().equals(scopeKey) && !access.canRead(familyId, baseline.scopeKey())) {
            baseline = null;
        }
        String baselineVersion = baseline != null && baseline.scopeKey().equals(scopeKey)
                ? baseline.calculationVersion() : null;
        var rows = new ArrayList<MonthValue>();
        var currentMonth = YearMonth.now(clock);
        for (YearMonth month = from; ; month = month.plusMonths(1)) {
            var stored = committed.months().get(month);
            if (stored != null) {
                rows.add(new MonthValue(month, scopeKey, stored.calculationVersion(), stored.availableKrw(),
                        Status.CONFIRMED, stored.confirmedAt()));
            } else {
                var status = month.isBefore(currentMonth) ? Status.MISSING : Status.UNCONFIRMED;
                rows.add(new MonthValue(month, scopeKey, baselineVersion, null, status, null));
            }
            if (month.equals(to)) {
                break;
            }
        }
        return new Report(familyId, scopeKey, baseline, List.copyOf(rows));
    }

    public interface Store {
        // A single committed snapshot, with month rows for the requested scope or the baseline scope.
        Committed readCommitted(UUID familyId, String requestedScopeKey, YearMonth from, YearMonth to);
    }

    @FunctionalInterface
    public interface ScopeAccess {
        // BE4 integration must validate the current collection and sharing consent for this saved scope.
        boolean canRead(UUID familyId, String scopeKey);
    }

    public enum Status { CONFIRMED, UNCONFIRMED, MISSING }

    public record Baseline(UUID analysisId, YearMonth referenceMonth, String scopeKey, String calculationVersion,
                           long availableKrw, Instant confirmedAt) {}

    public record MonthValue(YearMonth month, String scopeKey, String calculationVersion, Long availableKrw,
                             Status status, Instant confirmedAt) {}

    public record Report(UUID familyId, String scopeKey, Baseline baseline, List<MonthValue> months) {}

    public record Committed(Baseline baseline, Map<YearMonth, ConfirmedMonth> months) {}

    public record ConfirmedMonth(YearMonth month, String calculationVersion, long totalIncomeKrw,
                                 long totalFixedExpenseKrw, long availableKrw, Instant confirmedAt) {}

    public record Publication(String scopeKey, Baseline baseline, List<ConfirmedMonth> months) {}

    static Publication prepare(ConfirmedAnalysis analysis, String scopeVersion, Set<Grant> scope,
                               List<AppliedDecision> decisions, boolean initialBaseline) {
        var income = new HashMap<YearMonth, BigDecimal>();
        var expenses = new HashMap<YearMonth, BigDecimal>();
        for (var decision : decisions) {
            if (decision.included()) {
                var totals = decision.category() == Category.INCOME ? income : expenses;
                totals.merge(decision.month(), BigDecimal.valueOf(decision.appliedAmountKrw()), BigDecimal::add);
            }
        }
        String key = scopeKey(scopeVersion, scope);
        try {
            var months = analysis.analysisMonths().stream().map(month -> {
                long monthlyIncome = income.getOrDefault(month, BigDecimal.ZERO).longValueExact();
                long monthlyExpenses = expenses.getOrDefault(month, BigDecimal.ZERO).longValueExact();
                return new ConfirmedMonth(month, CALCULATION_VERSION, monthlyIncome, monthlyExpenses,
                        Math.subtractExact(monthlyIncome, monthlyExpenses), analysis.confirmedAt());
            }).toList();
            var baseline = initialBaseline ? new Baseline(analysis.analysisId(), analysis.analysisMonths().getLast(),
                    key, CALCULATION_VERSION, analysis.monthlyAvailableKrw(), analysis.confirmedAt()) : null;
            return new Publication(key, baseline, months);
        } catch (ArithmeticException exception) {
            throw new AnalysisFailure(FailureCode.DATA_CONFLICT);
        }
    }

    private static String scopeKey(String scopeVersion, Set<Grant> scope) {
        var input = new StringBuilder();
        append(input, CALCULATION_VERSION);
        append(input, scopeVersion);
        scope.stream().map(grant -> {
            var row = new StringBuilder();
            append(row, grant.subjectKey());
            append(row, grant.institutionCode());
            append(row, grant.sector().name());
            grant.allowedKeys().stream().sorted().forEach(key -> append(row, key));
            return row.toString();
        }).sorted().forEach(row -> append(input, row));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(input.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    private static void append(StringBuilder target, String value) {
        target.append(value.length()).append(':').append(value);
    }
}
