package com.woori.childasset.planreview;

import static com.woori.childasset.planreview.integration.ReviewPartners.*;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.ObjectMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.YearMonth;
import java.util.*;

@Repository
public class ReviewStore {
    public record Event(
            UUID eventId,
            UUID familyId,
            String direction,
            String status,
            @com.fasterxml.jackson.annotation.JsonIgnore String scopeKey,
            @com.fasterxml.jackson.annotation.JsonIgnore java.time.YearMonth streakStartMonth,
            @com.fasterxml.jackson.annotation.JsonIgnore java.time.YearMonth detectedMonth) {
        public String getTitle() {
            return direction.equals("DECREASE")
                    ? "최근 3개월 동안 저축 여력이 줄었어요."
                    : "최근 3개월 동안 저축 여력이 늘었어요.";
        }
    }

    public record Review(
            UUID reviewId,
            UUID eventId,
            UUID childId,
            UUID planId,
            int baseRevisionNo,
            String proposalStatus,
            Long revisedMonthlyBudgetKrw,
            @com.fasterxml.jackson.annotation.JsonIgnore UUID requester,
            @com.fasterxml.jackson.annotation.JsonIgnore Plan snapshot) {}

    public record Option(
            UUID optionId,
            UUID reviewId,
            Compared comparison,
            String explanation,
            com.woori.childasset.planreview.adjustment.SavingsReviewAgent.Evidence evidence) {}

    public record ApprovalState(
            UUID optionId,
            String approvalStatus,
            java.time.LocalDateTime expiresAt,
            int confirmedCount) {}

    public record MonthlyAvailability(YearMonth month, long availableKrw) {}

    public record AvailabilityTrend(long baselineAvailableKrw, List<MonthlyAvailability> months) {}

    public record Detail(
            Event event, Review review, List<Option> options, ApprovalState approval, String preparationStatus,
            Map<String, String> productNames, AvailabilityTrend availabilityTrend) {}

    AvailabilityTrend availabilityTrend(Event event) {
        var baseline = one("""
                SELECT a.monthly_available_krw
                FROM review_events e
                JOIN finance_analyses a ON a.id = e.baseline_analysis_id
                  AND a.family_id = e.family_id AND a.scope_key = e.scope_key
                WHERE e.id = ? AND a.status = 'CONFIRMED'
                """, (row, index) -> row.getLong(1), event.eventId().toString());
        if (baseline.isEmpty()) return null;
        var months = db.query("""
                SELECT month_start, available_krw FROM finance_monthly_values
                WHERE family_id = ? AND scope_key = ? AND status = 'CONFIRMED'
                  AND month_start BETWEEN ? AND ?
                ORDER BY month_start
                """, (row, index) -> new MonthlyAvailability(
                    YearMonth.from(row.getDate("month_start").toLocalDate()), row.getLong("available_krw")),
                event.familyId().toString(), event.scopeKey(), event.streakStartMonth().atDay(1),
                event.detectedMonth().atDay(1));
        return new AvailabilityTrend(baseline.get(), List.copyOf(months));
    }

    Map<String, String> productNames(Review review) {
        return productNames(review.planId(), review.baseRevisionNo());
    }

    Map<String, String> productNames(UUID planId, int revisionNo) {
        return db.query("""
                SELECT i.id, p.name FROM plan_revision_items i
                JOIN product_options o ON o.id = i.product_option_id
                JOIN products p ON p.id = o.product_id
                WHERE i.plan_id = ? AND i.revision_no = ?
                """, rows -> {
                    Map<String, String> names = new HashMap<>();
                    while (rows.next()) names.put(rows.getString("id"), rows.getString("name"));
                    return Map.copyOf(names);
                }, planId.toString(), revisionNo);
    }

    ApprovalState approval(UUID event, UUID review) {
        return one(
                        """
                        SELECT a.option_id, IF(a.expires_at<=UTC_TIMESTAMP(6),'EXPIRED',a.status) state,a.expires_at,
                               (SELECT COUNT(*) FROM plan_change_approvals s WHERE s.approval_round_id=a.id) count_approved
                        FROM plan_change_approval_rounds a JOIN plan_review_options o ON o.id=a.option_id
                        WHERE a.open_event_key=? AND o.review_id=?
                        """,
                        (r, i) ->
                                new ApprovalState(
                                        id(r, "option_id"),
                                        r.getString("state"),
                                        r.getObject("expires_at", java.time.LocalDateTime.class),
                                        r.getInt("count_approved")),
                        event.toString(),
                        review.toString())
                .orElse(null);
    }

    final JdbcTemplate db;
    final ObjectMapper json;

    public ReviewStore(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    JdbcTemplate jdbc() {
        return db;
    }

    ObjectMapper mapper() {
        return json;
    }

    RowMapper<Event> eventRow() {
        return eventRow;
    }

    <T> Optional<T> one(String query, RowMapper<T> mapper, Object... args) {
        return db.query(query, mapper, args).stream().findFirst();
    }

    static UUID id(ResultSet row, String name) throws SQLException {
        return UUID.fromString(row.getString(name));
    }

    static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    final RowMapper<Event> eventRow =
            (r, i) ->
                    new Event(
                            id(r, "id"),
                            id(r, "family_id"),
                            r.getString("direction"),
                            r.getString("status"),
                            r.getString("scope_key"),
                            java.time.YearMonth.from(r.getDate("streak_start_month").toLocalDate()),
                            java.time.YearMonth.from(r.getDate("detected_month").toLocalDate()));

    Event event(UUID id, boolean lock) {
        return one(
                        "SELECT * FROM review_events WHERE id=?" + (lock ? " FOR UPDATE" : ""),
                        eventRow,
                        id.toString())
                .orElseThrow(ReviewStore::missing);
    }

    private Review readReview(ResultSet r, int i) throws SQLException {
        return new Review(
                id(r, "id"),
                id(r, "event_id"),
                id(r, "child_id"),
                id(r, "plan_id"),
                r.getInt("base_revision_no"),
                r.getString("status"),
                r.getObject("revised_monthly_budget_krw", Long.class),
                id(r, "requested_by_user_id"),
                json.readValue(r.getString("plan_snapshot"), Plan.class));
    }

    Review review(UUID id) {
        return one("SELECT * FROM plan_reviews WHERE id=?", this::readReview, id.toString())
                .orElseThrow(ReviewStore::missing);
    }

    Optional<Review> latest(UUID event, UUID child) {
        return one(
                "SELECT * FROM plan_reviews WHERE event_id=? AND child_id=? ORDER BY created_at"
                    + " DESC,id DESC LIMIT 1",
                this::readReview,
                event.toString(),
                child.toString());
    }

    private Option readOption(ResultSet r, int i) throws SQLException {
        return new Option(
                id(r, "id"),
                id(r, "review_id"),
                json.readValue(r.getString("comparison_json"), Compared.class),
                r.getString("explanation"),
                r.getString("evidence_json") == null
                        ? null
                        : json.readValue(
                                r.getString("evidence_json"),
                                com.woori.childasset.planreview.adjustment.SavingsReviewAgent
                                        .Evidence.class));
    }

    Option option(UUID id) {
        return one(
                        "SELECT * FROM plan_review_options WHERE active=TRUE AND id=?",
                        this::readOption,
                        id.toString())
                .orElseThrow(ReviewStore::missing);
    }

    List<Option> options(UUID review) {
        return db.query(
                "SELECT * FROM plan_review_options WHERE active=TRUE AND review_id=? ORDER BY"
                    + " comparison_no",
                this::readOption,
                review.toString());
    }

    Option saveOption(
            UUID review,
            int number,
            Compared comparison,
            String explanation,
            com.woori.childasset.planreview.adjustment.SavingsReviewAgent.Evidence evidence) {
        UUID id = UUID.randomUUID();
        db.update(
                "INSERT INTO"
                    + " plan_review_options(id,review_id,simulation_id,comparison_no,comparison_json,explanation,evidence_json)"
                    + " VALUES(?,?,?,?,?,?,?)",
                id.toString(),
                review.toString(),
                comparison.simulationId().toString(),
                number,
                json.writeValueAsString(comparison),
                explanation,
                evidence == null ? null : json.writeValueAsString(evidence));
        return new Option(id, review, comparison, explanation, evidence);
    }

    static void requireOpen(Event event) {
        if (!event.status().equals("OPEN")) throw conflict("이미 종료한 안내입니다.");
    }
}
