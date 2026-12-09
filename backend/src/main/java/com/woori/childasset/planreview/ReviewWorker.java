package com.woori.childasset.planreview;

import static com.woori.childasset.planreview.ReviewStore.*;
import static com.woori.childasset.planreview.integration.ReviewPartners.*;

import com.woori.childasset.planreview.adjustment.SavingsReviewAgent;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;

@Service
public class ReviewWorker {
    private final ReviewWorkflow flow;
    private final ReviewStore store;
    private final SavingsReviewAgent agent;
    private final TransactionTemplate tx;

    public ReviewWorker(
            ReviewWorkflow flow,
            ReviewStore store,
            SavingsReviewAgent agent,
            TransactionTemplate tx) {
        this.flow = flow;
        this.store = store;
        this.agent = agent;
        this.tx = tx;
    }

    @Scheduled(
            fixedDelayString = "${be4.review.poll-ms:1500}",
            initialDelayString = "${be4.review.poll-ms:1500}")
    public void runPending() {
        var ids =
                store.jdbc()
                        .queryForList(
                                """
                                SELECT id FROM plan_reviews WHERE status='PREPARING' AND (lease_until IS NULL OR lease_until < UTC_TIMESTAMP(6))
                                ORDER BY created_at LIMIT 10
                                """,
                                String.class);
        for (String id : ids) run(UUID.fromString(id));
    }

    public void run(UUID id) {
        UUID token = UUID.randomUUID();
        if (store.jdbc()
                        .update(
                                """
                                UPDATE plan_reviews SET worker_token=?,lease_until=UTC_TIMESTAMP(6)+INTERVAL 5 MINUTE
                                WHERE id=? AND status='PREPARING' AND (lease_until IS NULL OR lease_until < UTC_TIMESTAMP(6))
                                """,
                                token.toString(),
                                id.toString())
                == 0) return;
        Review review = store.review(id);
        try {
            Event event = store.event(review.eventId(), false);
            checkCurrent(event, review);
            // 이전 버전에서 접수한 작업은 당시 스냅샷에 저장한 비교 예산으로 마무리한다.
            Plan comparisonPlan = review.revisedMonthlyBudgetKrw() == null ? review.snapshot()
                    : review.snapshot().withBudget(review.revisedMonthlyBudgetKrw());
            var options = agent.prepare(id, comparisonPlan, connected(flow.planningProvider()));
            tx.executeWithoutResult(
                    status -> {
                        Event current = store.event(review.eventId(), true);
                        if (!owns(id, token)) return;
                        checkCurrent(current, review);
                        if (options.isEmpty()) {
                            finish(id, token, "NO_OPTIONS", null);
                            return;
                        }
                        int next = nextOption(id);
                        for (var option : options)
                            store.saveOption(
                                    id,
                                    next++,
                                    option.comparison(),
                                    option.explanation(),
                                    option.evidence());
                        finish(id, token, "READY", null);
                    });
        } catch (RuntimeException failure) {
            Throwable root = failure;
            while (root.getCause() != null && root.getCause() != root) root = root.getCause();
            String stage = root instanceof org.springframework.web.server.ResponseStatusException problem
                    ? problem.getStatusCode() + ":" + problem.getReason() : root.getClass().getSimpleName();
            org.slf4j.LoggerFactory.getLogger(ReviewWorker.class).warn(
                    "BE4 review {} failed: {} ({})", id, stage, root.getMessage());
            finish(id, token, "FAILED", "CALCULATION_FAILED");
        }
    }

    private boolean owns(UUID id, UUID token) {
        return store.jdbc()
                        .queryForObject(
                                "SELECT COUNT(*) FROM plan_reviews WHERE id=? AND worker_token=?"
                                    + " AND status='PREPARING' FOR UPDATE",
                                Integer.class,
                                id.toString(),
                                token.toString())
                == 1;
    }

    int nextOption(UUID id) {
        return store.jdbc()
                .queryForObject(
                        "SELECT COALESCE(MAX(comparison_no),0)+1 FROM plan_review_options WHERE"
                            + " review_id=?",
                        Integer.class,
                        id.toString());
    }

    private void checkCurrent(Event event, Review review) {
        requireOpen(event);
        flow.checkScope(review.requester(), event);
        connected(flow.accessProvider())
                .requireChild(review.requester(), event.familyId(), review.childId(), true);
        if (!connected(flow.planningProvider())
                .current(event.familyId(), review.childId())
                .equals(review.snapshot())) throw conflict("목표 또는 계획이 변경됐습니다.");
    }

    private void finish(UUID id, UUID token, String state, String error) {
        store.jdbc()
                .update(
                        """
                        UPDATE plan_reviews SET status=?,failure_code=?,completed_at=UTC_TIMESTAMP(6),worker_token=NULL,lease_until=NULL
                        WHERE id=? AND worker_token=? AND status='PREPARING'
                        """,
                        state,
                        error,
                        id.toString(),
                        token.toString());
    }
}
