package com.woori.childasset.householdfinance.analysis;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.woori.childasset.householdfinance.analysis.AnalysisDraft.ScopeSummary;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.Comparison;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.ConfirmedAnalysis;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.Intent;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.Replay;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.SaveContext;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.Store;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.Stored;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AnalysisFailure;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.FailureCode;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.RequestKey;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Grant;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Availability;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

final class JdbcFinanceConfirmations implements Store {
    private static final String ANALYSES = """
            SELECT a.*, s.scope_snapshot, r.scope_summary, r.comparison, r.request_intent
              FROM finance_analyses a
              JOIN finance_analysis_scopes s ON s.family_id = a.family_id AND s.scope_key = a.scope_key
              LEFT JOIN finance_confirmation_requests r ON r.analysis_id = a.id
             WHERE a.family_id = :family AND a.status = 'CONFIRMED'
            """;

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final TransactionTemplate transaction;

    JdbcFinanceConfirmations(JdbcClient jdbc, ObjectMapper json, PlatformTransactionManager transactions) {
        this.jdbc = jdbc;
        this.json = json;
        transaction = new TransactionTemplate(transactions);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Override
    public Optional<Replay> findReplay(RequestKey key) {
        return jdbc.sql(ANALYSES + " AND r.user_id = :actor AND r.request_key = :request")
                .param("family", key.familyId().toString()).param("actor", key.actorId().toString())
                .param("request", key.idempotencyKey().toString())
                .query((rs, row) -> new Replay(json.readValue(rs.getString("request_intent"), Intent.class), read(rs)))
                .optional();
    }

    @Override
    public Optional<Stored> find(UUID family, UUID analysis) {
        return jdbc.sql(ANALYSES + " AND a.id = :analysis")
                .param("family", family.toString()).param("analysis", analysis.toString())
                .query((rs, row) -> read(rs)).optional();
    }

    @Override
    public Optional<Stored> newestMatching(UUID family, Predicate<Stored> allowed) {
        try (var rows = jdbc.sql(ANALYSES + " ORDER BY a.confirmed_at DESC, a.id DESC")
                .param("family", family.toString()).query((rs, row) -> read(rs)).stream()) {
            return rows.filter(allowed).findFirst();
        }
    }

    @Override
    public Stored confirm(RequestKey key, Intent intent, Function<SaveContext, Stored> operation) {
        return transaction.execute(status -> {
            if (jdbc.sql("SELECT id FROM families WHERE id = :family FOR UPDATE")
                    .param("family", key.familyId().toString()).query(String.class).optional().isEmpty()) {
                throw new AnalysisFailure(FailureCode.FORBIDDEN);
            }
            var replay = findReplay(key);
            if (replay.isPresent()) {
                return operation.apply(new SaveContext(replay.get(), true, null));
            }
            var existing = find(key.familyId(), intent.analysisId()).isPresent();
            var previous = newestMatching(key.familyId(), ignored -> true).orElse(null);
            var saved = operation.apply(new SaveContext(null, existing, previous));
            save(key, intent, saved);
            return find(key.familyId(), intent.analysisId())
                    .orElseThrow(() -> new AnalysisFailure(FailureCode.UPSTREAM_UNAVAILABLE));
        });
    }

    private Stored read(ResultSet rs) throws SQLException {
        String summary = rs.getString("scope_summary");
        // Older seed rows have no verifiable grant snapshot. Keep them for database consistency
        // and give them no readable grant scope.
        var scope = summary == null ? new ScopeSnapshot("", Set.of())
                : json.readValue(rs.getString("scope_snapshot"), ScopeSnapshot.class);
        var comparison = rs.getString("comparison");
        var analysis = new ConfirmedAnalysis(uuid(rs, "id"), uuid(rs, "family_id"), rs.getString("status"),
                Availability.valueOf(rs.getString("availability_code")),
                json.readValue(rs.getString("analysis_months"), new TypeReference<List<YearMonth>>() {}),
                summary == null ? null : json.readValue(summary, ScopeSummary.class),
                rs.getLong("monthly_avg_income_krw"), rs.getLong("monthly_avg_fixed_expense_krw"),
                rs.getLong("monthly_available_krw"), rs.getObject("confirmed_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                comparison == null ? null : json.readValue(comparison, Comparison.class));
        return new Stored(analysis, rs.getBoolean("is_initial_baseline"), uuid(rs, "confirmed_by_user_id"),
                scope.version(), scope.grants(), List.of(), null);
    }

    private void save(RequestKey key, Intent intent, Stored saved) {
        var result = saved.analysis();
        var published = saved.monthlyValues();
        String family = result.familyId().toString();
        String id = result.analysisId().toString();
        String scopeKey = published.scopeKey();
        var at = utc(result.confirmedAt());
        jdbc.sql("""
                INSERT INTO finance_analysis_scopes (family_id, scope_key, scope_snapshot, calculation_version, created_at)
                VALUES (?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE scope_key = finance_analysis_scopes.scope_key
                """).params(family, scopeKey, json.writeValueAsString(new ScopeSnapshot(saved.scopeVersion(), saved.scope())),
                        published.months().getFirst().calculationVersion(), at).update();
        jdbc.sql("""
                INSERT INTO finance_analyses (id, family_id, scope_key, analysis_months, availability_code, status,
                    monthly_avg_income_krw, monthly_avg_fixed_expense_krw, monthly_available_krw, is_initial_baseline,
                    initial_baseline_family_id, confirmed_by_user_id, confirmed_at)
                VALUES (:id, :family, :scope, :months, :availability, 'CONFIRMED', :income, :expense, :available,
                    :baseline, :baselineFamily, :actor, :at)
                """).param("id", id).param("family", family).param("scope", scopeKey)
                .param("months", json.writeValueAsString(result.analysisMonths()))
                .param("availability", result.availabilityCode().name()).param("income", result.monthlyAvgIncomeKrw())
                .param("expense", result.monthlyAvgFixedExpenseKrw()).param("available", result.monthlyAvailableKrw())
                .param("baseline", saved.initialBaseline()).param("baselineFamily", saved.initialBaseline() ? family : null)
                .param("actor", saved.confirmedBy().toString()).param("at", at).update();
        for (var item : saved.decisions()) {
            jdbc.sql("""
                    INSERT INTO finance_analysis_decisions (analysis_id, source_item_key, month_start, category,
                        is_included, applied_amount_krw, reason_code)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """).params(id, sourceKey(item.source()), item.month().atDay(1), item.category().name(),
                            item.included(), item.appliedAmountKrw(), item.reasonCode()).update();
        }
        for (var month : published.months()) {
            jdbc.sql("""
                    INSERT INTO finance_monthly_values (family_id, scope_key, month_start, total_income_krw,
                        total_fixed_expense_krw, available_krw, status, confirmed_at)
                    VALUES (?, ?, ?, ?, ?, ?, 'CONFIRMED', ?) AS incoming
                    ON DUPLICATE KEY UPDATE total_income_krw = incoming.total_income_krw,
                        total_fixed_expense_krw = incoming.total_fixed_expense_krw,
                        available_krw = incoming.available_krw, status = incoming.status, confirmed_at = incoming.confirmed_at
                    """).params(family, scopeKey, month.month().atDay(1), month.totalIncomeKrw(),
                            month.totalFixedExpenseKrw(), month.availableKrw(), at).update();
        }
        jdbc.sql("""
                INSERT INTO finance_confirmation_requests (family_id, user_id, request_key, analysis_id,
                    request_intent, scope_summary, comparison)
                VALUES (:family, :actor, :key, :id, :intent, :summary, :comparison)
                """).param("family", family).param("actor", key.actorId().toString())
                .param("key", key.idempotencyKey().toString()).param("id", id)
                .param("intent", json.writeValueAsString(intent)).param("summary", json.writeValueAsString(result.scopeSummary()))
                .param("comparison", result.comparison() == null ? null : json.writeValueAsString(result.comparison())).update();
    }

    private String sourceKey(TransactionPreprocessor.SourceRef source) {
        try {
            byte[] input = json.writeValueAsString(source).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    private static UUID uuid(ResultSet row, String column) throws SQLException {
        return UUID.fromString(row.getString(column));
    }

    private static LocalDateTime utc(Instant at) {
        return LocalDateTime.ofInstant(at, ZoneOffset.UTC);
    }

    private record ScopeSnapshot(String version, Set<Grant> grants) {}
}
