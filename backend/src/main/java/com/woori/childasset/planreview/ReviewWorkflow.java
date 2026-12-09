package com.woori.childasset.planreview;

import static com.woori.childasset.planreview.ReviewStore.*;
import static com.woori.childasset.planreview.integration.ReviewPartners.*;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class ReviewWorkflow {
    final ReviewStore store;
    final ObjectProvider<Access> access;
    final ObjectProvider<Planning> planning;

    public ReviewWorkflow(
            ReviewStore store, ObjectProvider<Access> access, ObjectProvider<Planning> planning) {
        this.store = store;
        this.access = access;
        this.planning = planning;
    }

    ObjectProvider<Access> accessProvider() {
        return access;
    }

    ObjectProvider<Planning> planningProvider() {
        return planning;
    }

    public Optional<Event> active(UUID user, UUID family) {
        connected(access).requireFamily(user, family, false);
        var active =
                store.one(
                        "SELECT * FROM review_events WHERE family_id=? AND status='OPEN' ORDER BY"
                            + " created_at DESC,id DESC LIMIT 1",
                        store.eventRow(),
                        family.toString());
        active.ifPresent(event -> checkScope(user, event));
        return active;
    }

    void checkScope(UUID user, Event event) {
        connected(access).requireScope(user, event.familyId(), event.scopeKey());
    }

    @Transactional(readOnly = true)
    public Detail detail(UUID user, UUID eventId, UUID child) {
        Event event = store.event(eventId, false);
        connected(access).requireFamily(user, event.familyId(), false);
        checkScope(user, event);
        if (child != null) connected(access).requireChild(user, event.familyId(), child, false);
        var trend = store.availabilityTrend(event);
        if (child == null) return new Detail(event, null, List.of(), null, null, Map.of(), trend);
        var review = store.latest(eventId, child).orElse(null);
        if (review != null && review.proposalStatus().equals("CANCELLED") && event.status().equals("OPEN"))
            return new Detail(event, null, List.of(), null, null, Map.of(), trend);
        if (review != null
                && event.status().equals("OPEN")
                && review.proposalStatus().equals("READY")
                && !connected(planning)
                        .current(event.familyId(), child)
                        .equals(review.snapshot())) {
            review =
                    new Review(
                            review.reviewId(),
                            eventId,
                            child,
                            review.planId(),
                            review.baseRevisionNo(),
                            "STALE",
                            review.revisedMonthlyBudgetKrw(),
                            review.requester(),
                            review.snapshot());
        }
        var options =
                event.status().equals("OPEN")
                                && review != null
                                && review.proposalStatus().equals("READY")
                        ? store.options(review.reviewId())
                        : List.<Option>of();
        return new Detail(
                event,
                review,
                options,
                options.isEmpty() ? null : store.approval(eventId, review.reviewId()),
                review == null ? null : review.proposalStatus(),
                options.isEmpty() ? Map.of() : store.productNames(review),
                trend);
    }

    @Transactional
    public Review calculate(UUID user, UUID eventId, UUID child, long revisedMonthlyBudgetKrw) {
        Event event = store.event(eventId, true);
        connected(access).requireChild(user, event.familyId(), child, true);
        checkScope(user, event);
        requireOpen(event);
        if (!event.direction().equals("DECREASE")) throw conflict("기존 상품 감액은 하락 안내에서 요청할 수 있습니다.");
        Plan plan = connected(planning).current(event.familyId(), child);
        if (!child.equals(plan.childId())) throw conflict("대상 자녀 불일치");
        if (revisedMonthlyBudgetKrw < 0 || revisedMonthlyBudgetKrw >= plan.budgetKrw())
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "기존 납입액보다 작은 0원 이상의 금액을 입력해 주세요.");
        var existing = store.latest(eventId, child);
        if (existing.isPresent() && existing.get().snapshot().equals(plan)
                && Objects.equals(existing.get().revisedMonthlyBudgetKrw(), revisedMonthlyBudgetKrw)
                && !existing.get().proposalStatus().equals("CANCELLED")) {
            var review = existing.get();
            if (review.proposalStatus().equals("FAILED")) {
                store.jdbc()
                        .update(
                                "UPDATE plan_reviews SET"
                                    + " status='PREPARING',failure_code=NULL,completed_at=NULL"
                                    + " WHERE id=?",
                                review.reviewId().toString());
            }
            return store.review(review.reviewId());
        }
        // 동일 상품 버전에도 목표·재무 요약이 달라지면 이전 옵션과 승인을 무효화한다.
        if (existing.isPresent()
                && existing.get().planId().equals(plan.planId())
                && existing.get().baseRevisionNo() == plan.revisionNo()) {
            var old = existing.get();
            store.jdbc()
                    .update(
                            "UPDATE plan_reviews SET"
                                + " status='PREPARING',plan_snapshot=?,revised_monthly_budget_krw=?,requested_by_user_id=?,worker_token=NULL,lease_until=NULL,completed_at=NULL,failure_code=NULL"
                                + " WHERE id=?",
                            store.mapper().writeValueAsString(plan),
                            revisedMonthlyBudgetKrw,
                            user.toString(),
                            old.reviewId().toString());
            store.jdbc()
                    .update(
                            "UPDATE plan_review_options SET active=FALSE WHERE review_id=?",
                            old.reviewId().toString());
            invalidateRounds(eventId);
            return store.review(old.reviewId());
        }
        UUID review = UUID.randomUUID();
        store.jdbc()
                .update(
                        """
                        INSERT INTO plan_reviews(id,event_id,child_id,plan_id,base_revision_no,requested_by_user_id,plan_snapshot,revised_monthly_budget_krw,status)
                        VALUES(?,?,?,?,?,?,?,?,'PREPARING')
                        """,
                        review.toString(),
                        eventId.toString(),
                        child.toString(),
                        plan.planId().toString(),
                        plan.revisionNo(),
                        user.toString(),
                        store.mapper().writeValueAsString(plan),
                        revisedMonthlyBudgetKrw);
        return store.review(review);
    }

    void invalidateRounds(UUID event) {
        store.jdbc()
                .update(
                        "UPDATE plan_change_approval_rounds SET"
                            + " status='INVALID',open_event_key=NULL,closed_at=UTC_TIMESTAMP(6)"
                            + " WHERE open_event_key=?",
                        event.toString());
    }

    @Transactional
    public Event keep(UUID user, UUID eventId) {
        Event event = store.event(eventId, true);
        connected(access).requirePlanOwner(user, event.familyId());
        checkScope(user, event);
        if (event.status().equals("KEPT")) return event;
        requireOpen(event);
        invalidateRounds(eventId);
        store.jdbc()
                .update(
                        "UPDATE review_events SET"
                            + " status='KEPT',closed_by_user_id=?,closed_at=UTC_TIMESTAMP(6) WHERE"
                            + " id=?",
                        user.toString(),
                        eventId.toString());
        store.jdbc()
                .update(
                        "UPDATE plan_reviews SET status='CANCELLED',worker_token=NULL WHERE"
                            + " event_id=? AND status='PREPARING'",
                        eventId.toString());
        return store.event(eventId, false);
    }

    /**
     * 내 조건으로 비교하기의 결과 저장. 서버가 계산·검증한 맞춤안 하나를 검토 결과(READY)로 저장해,
     * 기존 미리보기·확정 화면과 다른 보호자 화면에서 그대로 쓰게 한다. 대화 내용은 저장하지 않는다.
     */
    @Transactional
    public Review saveCustomOption(UUID user, UUID eventId, UUID child, long monthlyBudgetKrw,
                                   Compared comparison, String explanation,
                                   com.woori.childasset.planreview.adjustment.SavingsReviewAgent.Evidence evidence) {
        Event event = store.event(eventId, true);
        connected(access).requireChild(user, event.familyId(), child, true);
        checkScope(user, event);
        requireOpen(event);
        if (!event.direction().equals("DECREASE")) throw conflict("기존 상품 감액은 하락 안내에서 요청할 수 있습니다.");
        Plan plan = connected(planning).current(event.familyId(), child);
        if (monthlyBudgetKrw < 0 || monthlyBudgetKrw >= plan.budgetKrw()) throw conflict("기존 납입액보다 작은 금액이어야 합니다.");
        var existing = store.latest(eventId, child);
        UUID review;
        if (existing.isPresent() && existing.get().planId().equals(plan.planId())
                && existing.get().baseRevisionNo() == plan.revisionNo()) {
            review = existing.get().reviewId();
            store.jdbc().update(
                    "UPDATE plan_reviews SET status='READY',plan_snapshot=?,revised_monthly_budget_krw=?,requested_by_user_id=?,"
                        + "worker_token=NULL,lease_until=NULL,completed_at=UTC_TIMESTAMP(6),failure_code=NULL WHERE id=?",
                    store.mapper().writeValueAsString(plan), monthlyBudgetKrw, user.toString(), review.toString());
            store.jdbc().update("UPDATE plan_review_options SET active=FALSE WHERE review_id=?", review.toString());
            invalidateRounds(eventId);
        } else {
            review = UUID.randomUUID();
            store.jdbc().update(
                    """
                    INSERT INTO plan_reviews(id,event_id,child_id,plan_id,base_revision_no,requested_by_user_id,plan_snapshot,revised_monthly_budget_krw,status,completed_at)
                    VALUES(?,?,?,?,?,?,?,?,'READY',UTC_TIMESTAMP(6))
                    """,
                    review.toString(), eventId.toString(), child.toString(), plan.planId().toString(), plan.revisionNo(),
                    user.toString(), store.mapper().writeValueAsString(plan), monthlyBudgetKrw);
        }
        int next = store.jdbc().queryForObject(
                "SELECT COALESCE(MAX(comparison_no),0)+1 FROM plan_review_options WHERE review_id=?",
                Integer.class, review.toString());
        store.saveOption(review, next, comparison, explanation, evidence);
        return store.review(review);
    }
}
