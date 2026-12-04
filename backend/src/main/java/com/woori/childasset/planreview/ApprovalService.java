package com.woori.childasset.planreview;

import static com.woori.childasset.planreview.ReviewStore.*;
import static com.woori.childasset.planreview.integration.ReviewPartners.*;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.*;

@Service
public class ApprovalService {
    public record Decision(
            String approvalStatus,
            LocalDateTime expiresAt,
            UUID planId,
            Integer revisionNo,
            UUID changeId) {}

    public record Change(
            UUID changeId,
            LocalDateTime appliedAt,
            UUID planId,
            int baseRevisionNo,
            int revisionNo,
            Compared comparison) {}

    public record History(List<Change> items, UUID nextCursor) {}

    private record Round(
            String id,
            String option,
            String guardians,
            String finance,
            LocalDateTime expires,
            String status) {}

    private final ReviewWorkflow flow;
    private final ReviewStore store;
    private final TransactionTemplate tx;

    @org.springframework.beans.factory.annotation.Value("${be4.approval.single-guardian:false}")
    private boolean singleGuardian;

    public ApprovalService(ReviewWorkflow flow, ReviewStore store, TransactionTemplate tx) {
        this.flow = flow;
        this.store = store;
        this.tx = tx;
    }

    public Option edit(UUID user, UUID eventId, UUID reviewId, Map<String, Long> allocations) {
        if (allocations == null
                || allocations.isEmpty()
                || allocations.values().stream().anyMatch(v -> v == null || v < 0))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "납입액을 확인하세요.");
        Review review = store.review(reviewId);
        Event event = store.event(eventId, false);
        validate(user, event, review);
        Compared option =
                connected(flow.planningProvider())
                        .compareEdited(review.snapshot(), allocations)
                        .orElseThrow(() -> conflict("상품 조건에 맞는 감액안을 입력하세요."));
        return tx.execute(
                status -> {
                    Event locked = store.event(eventId, true);
                    Review latest = store.review(reviewId);
                    validate(user, locked, latest);
                    if (!latest.snapshot().equals(review.snapshot())
                            || !Objects.equals(latest.revisedMonthlyBudgetKrw(), review.revisedMonthlyBudgetKrw()))
                        throw conflict("검토 조건 변경");
                    int next =
                            store.jdbc()
                                    .queryForObject(
                                            "SELECT COALESCE(MAX(comparison_no),0)+1 FROM"
                                                    + " plan_review_options WHERE review_id=?",
                                            Integer.class,
                                            reviewId.toString());
                    return store.saveOption(reviewId, next, option, "보호자 직접 비교", null);
                });
    }

    private void validate(UUID user, Event event, Review review) {
        connected(flow.accessProvider())
                .requireChild(user, event.familyId(), review.childId(), true);
        flow.checkScope(user, event);
        requireOpen(event);
        if (!event.eventId().equals(review.eventId())
                || !review.proposalStatus().equals("READY")
                || !store.latest(event.eventId(), review.childId())
                        .map(Review::reviewId)
                        .orElseThrow()
                        .equals(review.reviewId())
                || !connected(flow.planningProvider())
                        .current(event.familyId(), review.childId())
                        .equals(review.snapshot())) throw conflict("최신 계획으로 다시 계산해 주세요.");
    }

    private Round round(String where, String value) {
        return store.one(
                        "SELECT * FROM plan_change_approval_rounds WHERE " + where + "=?",
                        (r, i) ->
                                new Round(
                                        r.getString("id"),
                                        r.getString("option_id"),
                                        r.getString("required_approver_ids"),
                                        r.getString("finance_version"),
                                        r.getObject("expires_at", LocalDateTime.class),
                                        r.getString("status")),
                        value)
                .orElse(null);
    }

    @Transactional
    public Decision apply(UUID user, UUID eventId, UUID optionId, String key) {
        if (key == null || key.isBlank() || key.length() > 200)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key 필요");
        Event event = store.event(eventId, true);
        connected(flow.accessProvider()).requireFamily(user, event.familyId(), true);
        Option option = store.option(optionId);
        Review review = store.review(option.reviewId());
        if (!eventId.equals(review.eventId())) throw missing();
        connected(flow.accessProvider())
                .requireChild(user, event.familyId(), review.childId(), true);
        flow.checkScope(user, event);
        String eventKey = eventId.toString(),
                userKey = user.toString(),
                optionKey = optionId.toString();
        LocalDateTime now =
                store.jdbc().queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class);
        Round old =
                store.one(
                                """
                                SELECT option_id,approval_round_id FROM plan_change_apply_requests
                                WHERE event_id=? AND user_id=? AND request_key_hash=SHA2(?,256)
                                """,
                                (r, i) -> {
                                    if (!optionKey.equals(r.getString("option_id")))
                                        throw conflict("다른 선택안에 사용한 요청 키입니다.");
                                    return r.getString("approval_round_id");
                                },
                                eventKey,
                                userKey,
                                key)
                        .map(id -> round("id", id))
                        .orElse(null);
        if (old != null && old.status().equals("APPLIED")) return applied(eventKey);
        validate(user, event, review);
        Set<UUID> guardians =
                connected(flow.accessProvider())
                        .currentApprovers(event.familyId(), review.childId());
        if (!guardians.contains(user) || guardians.size() > 2)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        // The local presentation policy permits one currently authorized guardian to confirm.
        if (singleGuardian) guardians = Set.of(user);
        var ordered = guardians.stream().map(UUID::toString).sorted().toList();
        Round active = round("open_event_key", eventKey);
        boolean same =
                active != null
                        && active.option().equals(optionKey)
                        && active.finance().equals(review.snapshot().financeVersion())
                        && Arrays.asList(
                                        store.mapper()
                                                .readValue(active.guardians(), String[].class))
                                .equals(ordered);
        if (old != null && (!same || !old.id().equals(active.id()) || !now.isBefore(old.expires())))
            throw conflict("새 확인이 필요합니다.");
        if (active != null && !now.isBefore(active.expires())) {
            // 만료 회차 종료를 커밋한 후 컨트롤러에서 409를 반환한다.
            flow.invalidateRounds(eventId);
            return new Decision("EXPIRED", active.expires(), null, null, null);
        }
        if (!same) {
            flow.invalidateRounds(eventId);
            String id = UUID.randomUUID().toString();
            store.jdbc()
                    .update(
                            """
                            INSERT INTO plan_change_approval_rounds(id,event_id,option_id,required_approver_ids,finance_version,status,open_event_key,first_confirmed_at,expires_at)
                            VALUES(?,?,?,?,?,'PENDING',?,?,?)
                            """,
                            id,
                            eventKey,
                            optionKey,
                            store.mapper().writeValueAsString(ordered),
                            review.snapshot().financeVersion(),
                            eventKey,
                            now,
                            now.plusHours(72));
            active = round("id", id);
        }
        store.jdbc()
                .update(
                        """
                        INSERT INTO plan_change_approvals VALUES(?,?,?) ON DUPLICATE KEY UPDATE approved_at=plan_change_approvals.approved_at
                        """,
                        active.id(),
                        userKey,
                        now);
        if (old == null)
            store.jdbc()
                    .update(
                            "INSERT INTO plan_change_apply_requests VALUES(?,?,SHA2(?,256),?,?,?)",
                            eventKey,
                            userKey,
                            key,
                            optionKey,
                            active.id(),
                            now);
        int count =
                store.jdbc()
                        .queryForObject(
                                "SELECT COUNT(*) FROM plan_change_approvals WHERE"
                                        + " approval_round_id=?",
                                Integer.class,
                                active.id());
        if (count < guardians.size())
            return new Decision("PENDING", active.expires(), null, null, null);

        Plan plan = review.snapshot();
        int version =
                connected(flow.planningProvider())
                        .apply(event.familyId(), plan, option.comparison(), guardians);
        if (version <= plan.revisionNo()) throw conflict("계획 저장 버전 불일치");
        UUID change = UUID.randomUUID();
        store.jdbc()
                .update(
                        "INSERT INTO plan_change_history VALUES(?,?,?,?,?,?,?,?,?)",
                        change.toString(),
                        eventKey,
                        active.id(),
                        plan.goalId().toString(),
                        plan.planId().toString(),
                        plan.revisionNo(),
                        version,
                        now,
                        store.mapper().writeValueAsString(option.comparison()));
        store.jdbc()
                .update(
                        "UPDATE plan_change_approval_rounds SET"
                                + " status='APPLIED',open_event_key=NULL,closed_at=? WHERE id=?",
                        now,
                        active.id());
        store.jdbc()
                .update(
                        "UPDATE review_events SET status='APPLIED',closed_at=?,closed_by_user_id=?"
                                + " WHERE id=?",
                        now,
                        userKey,
                        eventKey);
        return new Decision("APPLIED", null, plan.planId(), version, change);
    }

    private Decision applied(String event) {
        return store.one(
                        "SELECT * FROM plan_change_history WHERE event_id=?",
                        (r, i) ->
                                new Decision(
                                        "APPLIED",
                                        null,
                                        id(r, "plan_id"),
                                        r.getInt("new_revision_no"),
                                        id(r, "id")),
                        event)
                .orElseThrow();
    }

    public History history(UUID user, UUID goal, int limit, UUID cursor) {
        connected(flow.accessProvider()).requireGoal(user, goal);
        if (limit < 1 || limit > 100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limit 범위는 1~100");
        List<Object> args = new ArrayList<>();
        args.add(goal.toString());
        String where = "";
        if (cursor != null) {
            var time =
                    store.one(
                                    "SELECT applied_at FROM plan_change_history WHERE goal_id=? AND"
                                            + " id=?",
                                    (r, i) -> r.getObject(1, LocalDateTime.class),
                                    goal.toString(),
                                    cursor.toString())
                            .orElseThrow(
                                    () ->
                                            new ResponseStatusException(
                                                    HttpStatus.BAD_REQUEST, "cursor 오류"));
            where = " AND (applied_at,id)<(?,?)";
            args.add(time);
            args.add(cursor.toString());
        }
        args.add(limit + 1);
        var rows =
                store.jdbc()
                        .query(
                                "SELECT * FROM plan_change_history WHERE goal_id=?"
                                        + where
                                        + " ORDER BY applied_at DESC,id DESC LIMIT ?",
                                (r, i) ->
                                        new Change(
                                                id(r, "id"),
                                                r.getObject("applied_at", LocalDateTime.class),
                                                id(r, "plan_id"),
                                                r.getInt("base_revision_no"),
                                                r.getInt("new_revision_no"),
                                                store.mapper()
                                                        .readValue(
                                                                r.getString("comparison_json"),
                                                                Compared.class)),
                                args.toArray());
        return rows.size() > limit
                ? new History(rows.subList(0, limit), rows.get(limit - 1).changeId())
                : new History(rows, null);
    }
}
