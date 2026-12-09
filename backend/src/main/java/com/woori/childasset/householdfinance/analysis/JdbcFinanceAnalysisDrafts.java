package com.woori.childasset.householdfinance.analysis;

import static com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.FailureCode.*;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.Stored;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AccessSnapshot;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AnalysisFailure;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.Draft;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.DraftStore;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.Outcome;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.RequestKey;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.StoredDraft;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.Unavailable;

import tools.jackson.databind.ObjectMapper;

final class JdbcFinanceAnalysisDrafts implements DraftStore {
    private static final Duration TTL = Duration.ofMinutes(30);
    private static final Duration EXPIRED_ID_RETENTION = Duration.ofMinutes(30);
    private static final Duration COLLECTION_LEASE = Duration.ofMinutes(2);
    private static final Duration REPLAY_WAIT = Duration.ofSeconds(5);
    private static final Duration REPLAY_POLL = Duration.ofMillis(100);
    private static final String REQUEST_KEY = " WHERE family_id = :family AND user_id = :actor AND request_key = :request";
    private static final String DRAFT_KEY = " WHERE family_id = :family AND analysis_id = :analysis";

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final TransactionTemplate transaction;
    private final Clock clock;

    JdbcFinanceAnalysisDrafts(JdbcClient jdbc, ObjectMapper json, PlatformTransactionManager transactions, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
        transaction = new TransactionTemplate(transactions);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Override
    public Outcome getOrCreate(RequestKey key, AccessSnapshot access, boolean emptyBody, Supplier<Outcome> create) {
        var lease = UUID.randomUUID();
        long waitStarted = System.nanoTime();
        while (true) {
            var current = request(key, false).orElse(null);
            boolean active = current != null && !expired(current.expiresAt());
            if (!emptyBody) {
                throw new AnalysisFailure(active ? IDEMPOTENCY_CONFLICT : INVALID_INPUT);
            }
            if (!active) {
                current = reserve(key, access.version(), lease);
            }
            if (!current.scopeVersion().equals(access.version())) {
                throw new AnalysisFailure(STALE_CONTEXT);
            }
            if (lease.equals(current.lease())) {
                return collectAndSave(key, access.version(), lease, create);
            }
            if (current.lease() == null) {
                if (current.analysisId() == null) {
                    return json.readValue(current.unavailable(), Unavailable.class);
                }
                var draft = find(key.familyId(), current.analysisId())
                        .orElseThrow(() -> new AnalysisFailure(DRAFT_EXPIRED));
                return new Draft(draft.analysis());
            }

            // A different process owns collection. A bounded wait avoids keeping a DB connection open.
            if (System.nanoTime() - waitStarted >= REPLAY_WAIT.toNanos()) {
                throw new AnalysisFailure(UPSTREAM_UNAVAILABLE);
            }
            try {
                Thread.sleep(REPLAY_POLL);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AnalysisFailure(UPSTREAM_UNAVAILABLE);
            }
        }
    }

    private StartRequest reserve(RequestKey key, String scopeVersion, UUID lease) {
        return transaction.execute(status -> {
            var expiry = clock.instant().plus(COLLECTION_LEASE);
            requestSql("""
                    INSERT INTO finance_analysis_start_requests
                        (family_id, user_id, request_key, scope_version, lease_token, expires_at)
                    VALUES (:family, :actor, :request, :scope, :lease, :expires)
                    ON DUPLICATE KEY UPDATE request_key = finance_analysis_start_requests.request_key
                    """, key)
                    .param("scope", scopeVersion).param("lease", lease.toString())
                    .param("expires", utc(expiry)).update();
            var current = request(key, true).orElseThrow();
            if (!expired(current.expiresAt())) {
                return current;
            }
            requestSql("""
                    UPDATE finance_analysis_start_requests
                       SET scope_version = :scope, lease_token = :lease, expires_at = :expires,
                           analysis_id = NULL, unavailable_response = NULL
                    """ + REQUEST_KEY, key)
                    .param("scope", scopeVersion).param("lease", lease.toString())
                    .param("expires", utc(expiry)).update();
            return new StartRequest(scopeVersion, lease, expiry, null, null);
        });
    }

    private Outcome collectAndSave(RequestKey key, String scopeVersion, UUID lease, Supplier<Outcome> create) {
        try {
            var outcome = create.get();
            transaction.executeWithoutResult(status -> {
                var current = request(key, true).orElse(null);
                if (current == null || !lease.equals(current.lease())) {
                    throw new AnalysisFailure(UPSTREAM_UNAVAILABLE);
                }
                var expires = utc(clock.instant().plus(TTL));
                String analysisId = null;
                String unavailable = null;
                if (outcome instanceof Draft draft) {
                    analysisId = draft.analysis().analysisId().toString();
                    jdbc.sql("""
                            INSERT INTO finance_analysis_drafts
                                (family_id, analysis_id, scope_version, expires_at, draft_snapshot)
                            VALUES (:family, :analysis, :scope, :expires, :snapshot)
                            """).param("family", key.familyId().toString()).param("analysis", analysisId)
                            .param("scope", scopeVersion).param("expires", expires)
                            .param("snapshot", json.writeValueAsString(draft.analysis())).update();
                } else {
                    unavailable = json.writeValueAsString(outcome);
                }
                requestSql("""
                        UPDATE finance_analysis_start_requests
                           SET lease_token = NULL, expires_at = :expires, analysis_id = :analysis,
                               unavailable_response = :unavailable
                        """ + REQUEST_KEY, key)
                        .param("expires", expires).param("analysis", analysisId)
                        .param("unavailable", unavailable).update();
            });
            return outcome;
        } catch (RuntimeException failure) {
            try {
                requestSql("DELETE FROM finance_analysis_start_requests" + REQUEST_KEY + " AND lease_token = :lease", key)
                        .param("lease", lease.toString()).update();
            } catch (RuntimeException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    @Override
    public Optional<StoredDraft> find(UUID family, UUID analysis) {
        return readDraft(family, analysis, false);
    }

    @Override
    public AnalysisDraft update(UUID family, UUID analysis, Function<StoredDraft, AnalysisDraft> change) {
        return transaction.execute(status -> {
            var current = requireDraft(family, analysis);
            var updated = change.apply(current);
            checkExpiry(current.expiresAt());
            draftSql("UPDATE finance_analysis_drafts SET draft_snapshot = :snapshot" + DRAFT_KEY, family, analysis)
                    .param("snapshot", json.writeValueAsString(updated)).update();
            return updated;
        });
    }

    @Override
    public Stored withCurrent(UUID family, UUID analysis, Function<StoredDraft, Stored> operation) {
        return transaction.execute(status -> operation.apply(requireDraft(family, analysis)));
    }

    private StoredDraft requireDraft(UUID family, UUID analysis) {
        return readDraft(family, analysis, true).orElseThrow(() -> new AnalysisFailure(NOT_FOUND));
    }

    private Optional<StoredDraft> readDraft(UUID family, UUID analysis, boolean lock) {
        return draftSql("SELECT scope_version, expires_at, draft_snapshot FROM finance_analysis_drafts"
                + DRAFT_KEY + lockClause(lock), family, analysis)
                .query((rs, row) -> {
                    var expiry = rs.getObject("expires_at", LocalDateTime.class).toInstant(ZoneOffset.UTC);
                    checkExpiry(expiry);
                    var snapshot = rs.getString("draft_snapshot");
                    if (snapshot == null) {
                        throw new AnalysisFailure(DRAFT_EXPIRED);
                    }
                    return new StoredDraft(json.readValue(snapshot, AnalysisDraft.class), rs.getString("scope_version"), expiry);
                }).optional();
    }

    private Optional<StartRequest> request(RequestKey key, boolean lock) {
        return requestSql("""
                SELECT scope_version, lease_token, expires_at, analysis_id, unavailable_response
                  FROM finance_analysis_start_requests
                """ + REQUEST_KEY + lockClause(lock), key)
                .query((rs, row) -> new StartRequest(rs.getString("scope_version"), uuid(rs.getString("lease_token")),
                        rs.getObject("expires_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                        uuid(rs.getString("analysis_id")), rs.getString("unavailable_response"))).optional();
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    void sweepExpired() {
        var now = clock.instant();
        var cutoff = utc(now.minus(EXPIRED_ID_RETENTION));
        // Clear financial data first. Keep the ID briefly to preserve the expired-draft response.
        jdbc.sql("""
                UPDATE finance_analysis_drafts SET draft_snapshot = NULL
                 WHERE expires_at <= :now AND draft_snapshot IS NOT NULL ORDER BY expires_at LIMIT 500
                """).param("now", utc(now)).update();
        jdbc.sql("DELETE FROM finance_analysis_drafts WHERE expires_at <= :cutoff ORDER BY expires_at LIMIT 500")
                .param("cutoff", cutoff).update();
        jdbc.sql("""
                DELETE FROM finance_analysis_start_requests
                 WHERE expires_at <= :now AND (lease_token IS NULL OR expires_at <= :cutoff)
                 ORDER BY expires_at LIMIT 500
                """).param("now", utc(now)).param("cutoff", cutoff).update();
    }

    private JdbcClient.StatementSpec requestSql(String sql, RequestKey key) {
        return jdbc.sql(sql).param("family", key.familyId().toString()).param("actor", key.actorId().toString())
                .param("request", key.idempotencyKey().toString());
    }

    private JdbcClient.StatementSpec draftSql(String sql, UUID family, UUID analysis) {
        return jdbc.sql(sql).param("family", family.toString()).param("analysis", analysis.toString());
    }

    private void checkExpiry(Instant expiry) {
        if (expired(expiry)) {
            throw new AnalysisFailure(DRAFT_EXPIRED);
        }
    }

    private boolean expired(Instant expiry) {
        return !clock.instant().isBefore(expiry);
    }

    private static String lockClause(boolean lock) {
        return lock ? " FOR UPDATE" : "";
    }

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static UUID uuid(String value) {
        return value == null ? null : UUID.fromString(value);
    }

    private record StartRequest(String scopeVersion, UUID lease, Instant expiresAt, UUID analysisId, String unavailable) {}
}
