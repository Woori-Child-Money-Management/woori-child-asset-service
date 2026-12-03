package com.woori.childasset;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import static com.woori.childasset.planreview.integration.ReviewPartners.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.woori.childasset.planreview.*;
import com.woori.childasset.planreview.adjustment.SavingsReviewAgent;
import com.woori.childasset.planreview.adjustment.SavingsReviewAgent.Candidate;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;

@org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
@Tag("integration")
@SpringBootTest(properties = {"be4.review.poll-ms=3600000", "be4.push.poll-delay-ms=3600000"})
@Import(TestcontainersConfiguration.class)
class ReviewWorkflowIntegrationTest {
    @Autowired org.springframework.test.web.servlet.MockMvc mvc;
    @Autowired ReviewWorkflow flow;
    @Autowired ReviewWorker worker;
    @Autowired com.woori.childasset.planreview.notification.ChangeNotificationService notifications;
    @Autowired ApprovalService approval;
    @Autowired JdbcTemplate db;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    com.woori.childasset.planreview.notification.MockPushSender pushSender;
    @MockitoBean Access access;
    @MockitoBean Planning plans;
    @MockitoBean SavingsReviewAgent agent;
    final UUID baselineId = UUID.randomUUID();
    PlanReviewTestData data;
    UUID user = UUID.randomUUID(),
            other = UUID.randomUUID(),
            event = UUID.randomUUID(),
            child = UUID.randomUUID(),
            family = UUID.randomUUID(),
            goal = UUID.randomUUID(),
            planId = UUID.randomUUID();
    Plan plan =
            new Plan(
                    child,
                    goal,
                    planId,
                    1,
                    LocalDate.of(2027, 1, 1),
                    3_000_000,
                    500_000,
                    "confirmed-3");
    Compared comparison =
            new Compared(
                    UUID.randomUUID(),
                    Map.of("S", 300000L, "F", 200000L),
                    Map.of("S", 250000L, "F", 150000L),
                    new Projection(500000, 3120000, 0),
                    new Projection(400000, 3020000, 0),
                    0);

    @BeforeEach
    void setUp(TestInfo testInfo) {
        data = new PlanReviewTestData(db);
        data.baseline(family, baselineId, 500000, user, other);
        data.initialPlan(family, plan);
        data.comparison(comparison.simulationId(), plan, 400000);
        if (!testInfo.getTestMethod().orElseThrow().getName()
                .equals("decreaseNotifiesOnceAndWaitsForTheSelectedChildRequest")) {
            db.update(
                """
                INSERT INTO review_events(id,family_id,scope_key,baseline_analysis_id,direction,streak_start_month,detected_month,status)
                VALUES(?,?,?,?,'DECREASE','2026-01-01','2026-03-01','OPEN')
                """,
                event.toString(),
                family.toString(),
                "scope",
                baselineId.toString());
        }
        when(plans.current(family, child)).thenReturn(plan);
        mockPlanApply();
        when(access.currentApprovers(family, child)).thenReturn(Set.of(user, other));
        when(agent.prepare(any(), eq(plan.withBudget(400000)), same(plans)))
                .thenReturn(List.of(new Candidate(comparison, "목표일 전에 사용 가능", null)));
    }

    private void mockPlanApply() {
        when(plans.apply(eq(family), eq(plan), any(), anySet())).thenAnswer(invocation -> {
            Compared selected = invocation.getArgument(2);
            db.update("UPDATE plan_revisions SET is_current=FALSE,current_plan_key=NULL WHERE plan_id=?",
                    planId.toString());
            data.revision(plan, selected.simulationId(), 2, selected.proposed().monthlyKrw(), true);
            return 2;
        });
    }

    private UUID confirmedDecrease(int monthOffset) {
        var baselineMonth = java.time.YearMonth.of(2025, 12);
        long baselineAmount = db.queryForObject("SELECT monthly_available_krw FROM finance_analyses WHERE id=?",
                Long.class, baselineId.toString());
        var signal = new com.woori.childasset.planreview.notification.ChangeNotificationService.ConfirmedMonth(
                family, "scope", baselineId,
                new com.woori.childasset.planreview.notification.MonthlyCapacityDetector.Baseline(baselineMonth, baselineAmount),
                baselineMonth.plusMonths(monthOffset), true);
        return notifications.onMonthlyCapacityConfirmed(signal, month ->
                new com.woori.childasset.planreview.notification.MonthlyCapacityDetector.MonthlyValue(
                        db.queryForObject("""
                                SELECT available_krw FROM finance_monthly_values
                                WHERE family_id=? AND scope_key='scope' AND month_start=? AND status='CONFIRMED'
                                """, Long.class, family.toString(), month.atDay(1)), true))
                .orElseThrow();
    }

    @Test
    void decreaseNotifiesOnceAndWaitsForTheSelectedChildRequest() {
        for (int month = 1; month <= 4; month++) {
            db.update("""
                    INSERT INTO finance_monthly_values(family_id,scope_key,month_start,total_income_krw,
                        total_fixed_expense_krw,available_krw,status,confirmed_at)
                    VALUES(?,'scope',?,1000000,600000,400000,'CONFIRMED',NOW(6))
                    """, family.toString(), LocalDate.of(2026, month, 1));
        }
        UUID id = confirmedDecrease(3);
        UUID sibling = UUID.randomUUID();
        assertThat(confirmedDecrease(3)).isEqualTo(id);
        assertThat(confirmedDecrease(4)).isEqualTo(id);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM review_events WHERE family_id=?",
                Integer.class, family.toString())).isOne();
        assertThat(db.queryForObject("SELECT attempt_count FROM push_deliveries WHERE event_id=? AND status='ACCEPTED'",
                Integer.class, id.toString())).isOne();
        verify(pushSender, times(1)).send(id,
                com.woori.childasset.planreview.notification.MonthlyCapacityDetector.Result.DECREASE);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM push_deliveries WHERE event_id=?",
                Integer.class, id.toString())).isOne();
        assertThat(flow.detail(user, id, null).review()).isNull();
        assertThat(flow.detail(user, id, child).review()).isNull();
        assertThat(flow.detail(user, id, sibling).review()).isNull();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM plan_reviews WHERE event_id=?",
                Integer.class, id.toString())).isZero();
        verifyNoInteractions(agent, plans);

        var requested = flow.calculate(user, id, child, 400000);
        assertThat(flow.calculate(user, id, child, 400000).reviewId()).isEqualTo(requested.reviewId());
        worker.run(requested.reviewId());
        worker.run(requested.reviewId());
        var detail = flow.detail(user, id, child);
        assertThat(detail.review().proposalStatus()).isEqualTo("READY");
        assertThat(detail.review().revisedMonthlyBudgetKrw()).isEqualTo(400000L);
        assertThat(detail.options()).hasSize(1);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM plan_review_options WHERE review_id=?",
                Integer.class, requested.reviewId().toString())).isOne();
        assertThat(flow.detail(user, id, sibling).review()).isNull();
        verify(agent).prepare(requested.reviewId(), plan.withBudget(400000), plans);
        verify(plans, never()).current(family, sibling);
        verify(plans, never()).apply(any(), any(), any(), anySet());
    }

    UUID ready() {
        var review = flow.calculate(user, event, child, 400000);
        assertThat(review.proposalStatus()).isEqualTo("PREPARING");
        worker.run(review.reviewId());
        var detail = flow.detail(user, event, child);
        assertThat(detail.review().proposalStatus()).isEqualTo("READY");
        return detail.options().getFirst().optionId();
    }

    @Test
    void homeAndPushReadSameEventWithoutStartingCalculation() {
        assertThat(flow.active(user, family).orElseThrow().eventId())
                .isEqualTo(flow.detail(user, event, null).event().eventId());
        verifyNoInteractions(agent, plans);
        doThrow(new ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN))
                .when(access)
                .requireFamily(other, family, false);
        assertThatThrownBy(() -> flow.detail(other, event, null))
                .isInstanceOf(ResponseStatusException.class);
        flow.keep(user, event);
        assertThat(flow.active(user, family)).isEmpty();
        assertThat(flow.detail(user, event, null).event().status()).isEqualTo("KEPT");
    }

    @Test
    void increaseCanBeKeptButCannotStartReduction() {
        db.update("UPDATE review_events SET direction='INCREASE' WHERE id=?", event.toString());
        assertThatThrownBy(() -> flow.calculate(user, event, child, 400000))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(flow.keep(user, event).status()).isEqualTo("KEPT");
        verifyNoInteractions(agent);
    }

    @Test
    void repeatedCalculationRunsOnceAndBothGuardiansApplyOnce() {
        var first = flow.calculate(user, event, child, 400000);
        assertThat(flow.calculate(user, event, child, 400000).reviewId()).isEqualTo(first.reviewId());
        UUID option = ready();
        worker.run(first.reviewId());
        verify(agent, times(1)).prepare(any(), any(), any());
        assertThat(approval.apply(user, event, option, "first").approvalStatus())
                .isEqualTo("PENDING");
        assertThat(approval.apply(user, event, option, "again").approvalStatus())
                .isEqualTo("PENDING");
        assertThat(db.queryForObject("SELECT revision_no FROM plan_revisions WHERE current_plan_key=?",
                Integer.class, planId.toString())).isOne();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM plan_change_history WHERE event_id=?",
                Integer.class, event.toString())).isZero();
        verify(plans, never()).apply(any(), any(), any(), anySet());

        var done = approval.apply(other, event, option, "last");
        assertThat(done.approvalStatus()).isEqualTo("APPLIED");
        assertThat(approval.apply(other, event, option, "last")).isEqualTo(done);
        assertThat(approval.history(user, goal, 10, null).items())
                .extracting(ApprovalService.Change::changeId)
                .containsExactly(done.changeId());
        assertThat(db.queryForObject("SELECT revision_no FROM plan_revisions WHERE current_plan_key=?",
                Integer.class, planId.toString())).isEqualTo(2);
        assertThat(db.queryForObject("SELECT monthly_contribution_krw FROM plan_revisions WHERE current_plan_key=?",
                Long.class, planId.toString())).isEqualTo(400000L);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM plan_change_history WHERE event_id=?",
                Integer.class, event.toString())).isOne();
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM plan_change_approvals a JOIN plan_change_approval_rounds r
                ON a.approval_round_id=r.id WHERE r.event_id=? AND r.status='APPLIED'
                """, Integer.class, event.toString())).isEqualTo(2);
        verify(plans, times(1)).apply(any(), any(), any(), anySet());
    }

    @Test
    void detailAndCalculationUseAuthenticatedSubject() throws Exception {
        var url = "/api/v1/review-events/" + event;
        var userToken =
                org.springframework.security.test.web.servlet.request
                        .SecurityMockMvcRequestPostProcessors.jwt()
                        .jwt(j -> j.subject(user.toString()));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(url))
                .andExpect(
                        org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                                .isUnauthorized());
        mvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(url)
                                .with(userToken))
                .andExpect(
                        org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                                .isOk())
                .andExpect(
                        org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                                        "$.data.eventId")
                                .value(event.toString()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.streakStartMonth").value("2026-01"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.detectedMonth").value("2026-03"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.review").hasJsonPath());
        mvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                                        url + "/calculate")
                                .with(userToken)
                                .contentType("application/json")
                                .content("{\"childId\":\"" + child + "\",\"revisedMonthlyBudgetKrw\":449999}"))
                .andExpect(
                        org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                                .isAccepted())
                .andExpect(
                        org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                                        "$.data.proposalStatus")
                                .value("PREPARING"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.childId").value(child.toString()))
                .andExpect(
                        org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                                        "$.data.snapshot")
                                .doesNotExist());
        verifyNoInteractions(agent);
    }

    @Test
    void detailExposesValidatedOptionsInsideSelectedReview() throws Exception {
        var option = ready();
        var token = org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                .jwt().jwt(jwt -> jwt.subject(user.toString()));
        mvc.perform(get("/api/v1/review-events/" + event).param("childId", child.toString()).with(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.review.options[0].optionId").value(option.toString()))
                .andExpect(jsonPath("$.data.review.options[0].canConfirm").value(true))
                .andExpect(jsonPath("$.data.review.options[0].comparison.afterMonthlyKrw").value(400000))
                .andExpect(jsonPath("$.data.review.options[0].comparison.targetDate").value("2027-01-01"))
                .andExpect(jsonPath("$.data.review.options[0].comparison.changes.length()").value(2))
                .andExpect(jsonPath("$.data.review.options[0].comparison.violations").isArray());
    }

    @Test
    void withdrawnScopeCannotReadOrApply() {
        UUID option = ready();
        doThrow(new ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN))
                .when(access)
                .requireScope(user, family, "scope");
        assertThatThrownBy(() -> flow.detail(user, event, null))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> approval.apply(user, event, option, "withdrawn"))
                .isInstanceOf(ResponseStatusException.class);
        verify(plans, never()).apply(any(), any(), any(), anySet());
    }

    @Test
    void childSelectionDoesNotStartSiblingReview() {
        var sibling = UUID.randomUUID();
        ready();
        assertThat(flow.detail(user, event, sibling).review()).isNull();
        verify(plans, never()).current(family, sibling);
    }

    @Test
    void changedFinanceEvenAtSamePlanVersionInvalidatesOldOption() {
        UUID old = ready();
        var refreshed =
                new Plan(
                        child,
                        goal,
                        planId,
                        1,
                        plan.goalDate(),
                        plan.targetKrw(),
                        plan.budgetKrw(),
                        "new-finances");
        when(plans.current(family, child)).thenReturn(refreshed);
        assertThat(flow.detail(user, event, child).review().proposalStatus()).isEqualTo("STALE");
        when(agent.prepare(any(), eq(refreshed.withBudget(400000)), same(plans)))
                .thenReturn(List.of(new Candidate(comparison, "재확인", null)));
        var review = flow.calculate(user, event, child, 400000);
        worker.run(review.reviewId());
        var available = flow.detail(user, event, child).options();
        assertThat(available).hasSize(1);
        assertThat(available.getFirst().optionId()).isNotEqualTo(old);
        assertThatThrownBy(() -> approval.apply(user, event, old, "stale"))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void singleGuardianAppliesAndKeepCannotOverwriteResult() {
        when(access.currentApprovers(family, child)).thenReturn(Set.of(user));
        UUID option = ready();
        assertThat(approval.apply(user, event, option, "only").approvalStatus())
                .isEqualTo("APPLIED");
        assertThatThrownBy(() -> flow.keep(user, event))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(flow.detail(user, event, null).event().status()).isEqualTo("APPLIED");
    }

    @Test
    void racingKeepAndApplyProduceOnlyOneTerminalOutcome() throws Exception {
        UUID option = ready();
        approval.apply(user, event, option, "first");
        var barrier = new CyclicBarrier(2);
        Callable<String> keep =
                () -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    try {
                        return flow.keep(other, event).status();
                    } catch (ResponseStatusException e) {
                        return "CONFLICT";
                    }
                };
        Callable<String> apply =
                () -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    try {
                        return approval.apply(other, event, option, "last").approvalStatus();
                    } catch (ResponseStatusException e) {
                        return "CONFLICT";
                    }
                };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(keep);
            var b = pool.submit(apply);
            String terminal = flowResult(a, b);
            assertThat(flow.detail(user, event, null).event().status()).isEqualTo(terminal);
            assertThat(approval.history(user, goal, 10, null).items())
                    .hasSize(terminal.equals("APPLIED") ? 1 : 0);
        }
    }

    private String flowResult(Future<String> first, Future<String> second) throws Exception {
        var results = List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
        assertThat(results).containsOnlyOnce("CONFLICT");
        return results.stream().filter(s -> !s.equals("CONFLICT")).findFirst().orElseThrow();
    }

    @Test
    void historyPagesAreStableAndRequireCurrentAccess() {
        when(access.currentApprovers(family, child)).thenReturn(Set.of(user));
        UUID first = approval.apply(user, event, ready(), "first").changeId();
        doReturn(2).when(plans).apply(eq(family), eq(plan), any(), anySet());
        event = UUID.randomUUID();
        db.update(
                """
                INSERT INTO review_events(id,family_id,scope_key,baseline_analysis_id,direction,streak_start_month,detected_month,status)
                VALUES(?,?,?,?,'DECREASE','2026-05-01','2026-07-01','OPEN')
                """,
                event.toString(),
                family.toString(),
                "scope",
                baselineId.toString());
        when(access.currentApprovers(family, child)).thenReturn(Set.of(user));
        UUID second = approval.apply(user, event, ready(), "second").changeId();
        var page = approval.history(user, goal, 1, null);
        assertThat(page.nextCursor()).isEqualTo(second);
        var last = approval.history(user, goal, 1, page.nextCursor());
        assertThat(last.items().getFirst().changeId()).isEqualTo(first);
        assertThat(last.nextCursor()).isNull();
        doThrow(new ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN))
                .when(access)
                .requireGoal(other, goal);
        assertThatThrownBy(() -> approval.history(other, goal, 10, null))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void expiredApprovalRequiresFreshConfirmation() {
        UUID option = ready();
        approval.apply(user, event, option, "first");
        db.update(
                "UPDATE plan_change_approval_rounds SET expires_at=UTC_TIMESTAMP(6) WHERE"
                        + " event_id=?",
                event.toString());
        assertThat(approval.apply(other, event, option, "late").approvalStatus())
                .isEqualTo("EXPIRED");
        assertThat(approval.apply(other, event, option, "fresh").approvalStatus())
                .isEqualTo("PENDING");
        verify(plans, never()).apply(any(), any(), any(), anySet());
    }

    @Test
    void differentEditedOptionRequiresFreshGuardianSet() {
        UUID option = ready();
        approval.apply(user, event, option, "first");
        var review = flow.detail(user, event, child).review();
        when(plans.compareEdited(plan, comparison.after())).thenReturn(Optional.of(comparison));
        var edited = approval.edit(other, event, review.reviewId(), comparison.after());
        assertThatThrownBy(() -> approval.apply(user, event, edited.optionId(), "first"))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(approval.apply(other, event, edited.optionId(), "new"))
                .extracting(ApprovalService.Decision::approvalStatus)
                .isEqualTo("PENDING");
        assertThat(approval.apply(user, event, edited.optionId(), "confirm").approvalStatus())
                .isEqualTo("APPLIED");
    }

    @Test
    void changedGuardianSetAndStaleVersionCannotCombineOldApprovals() {
        UUID option = ready();
        approval.apply(user, event, option, "one");
        UUID replacement = UUID.randomUUID();
        when(access.currentApprovers(family, child)).thenReturn(Set.of(other, replacement));
        assertThat(approval.apply(other, event, option, "two").approvalStatus())
                .isEqualTo("PENDING");
        when(plans.current(family, child))
                .thenReturn(
                        new Plan(
                                child,
                                goal,
                                planId,
                                2,
                                plan.goalDate(),
                                plan.targetKrw(),
                                plan.budgetKrw(),
                                "new"));
        assertThatThrownBy(() -> approval.apply(replacement, event, option, "three"))
                .isInstanceOf(ResponseStatusException.class);
        verify(plans, never()).apply(any(), any(), any(), anySet());
    }

    @Test
    void finalWriteFailureRollsBackPartnerAndConfirmation() {
        // 파트너 쓰기도 같은 JDBC 트랜잭션에서 롤백되는지 검사한다.
        db.execute("CREATE TABLE IF NOT EXISTS test_plan_versions (id CHAR(36) PRIMARY KEY)");
        when(access.currentApprovers(family, child)).thenReturn(Set.of(user));
        when(plans.apply(any(), any(), any(), anySet()))
                .thenAnswer(
                        inv -> {
                            db.update(
                                    "INSERT INTO test_plan_versions VALUES(?)", planId.toString());
                            return 1; // 저장 후 버전 검증 실패
                        });
        UUID option = ready();
        assertThatThrownBy(() -> approval.apply(user, event, option, "only"))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(
                        db.queryForObject(
                                "SELECT COUNT(*) FROM test_plan_versions WHERE id=?",
                                Integer.class,
                                planId.toString()))
                .isZero();
        assertThat(approval.history(user, goal, 10, null).items()).isEmpty();
        assertThat(flow.detail(user, event, null).event().status()).isEqualTo("OPEN");
        assertThat(
                        db.queryForObject(
                                "SELECT COUNT(*) FROM plan_change_apply_requests WHERE event_id=?",
                                Integer.class,
                                event.toString()))
                .isZero();
    }

    @Test
    void concurrentFinalConfirmationIncrementsVersionOnce() throws Exception {
        UUID option = ready();
        approval.apply(user, event, option, "first");
        var barrier = new CyclicBarrier(2);
        Callable<ApprovalService.Decision> submit =
                () -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    return approval.apply(other, event, option, "last");
                };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(submit);
            var b = pool.submit(submit);
            assertThat(a.get(15, TimeUnit.SECONDS)).isEqualTo(b.get(15, TimeUnit.SECONDS));
        }
        verify(plans, times(1)).apply(any(), any(), any(), anySet());
    }

    @Test
    void keepDuringCalculationDiscardsLateResult() {
        var review = flow.calculate(user, event, child, 400000);
        when(agent.prepare(any(), any(), any()))
                .thenAnswer(
                        inv -> {
                            flow.keep(user, event);
                            return List.of(new Candidate(comparison, "late", null));
                        });
        worker.run(review.reviewId());
        assertThat(flow.detail(user, event, child).options()).isEmpty();
        assertThat(flow.detail(user, event, child).review().proposalStatus())
                .isEqualTo("CANCELLED");
    }

    @Test
    void changingRequestedBudgetInvalidatesTheOldApprovalAndUsesTheNewAmount() {
        UUID oldOption = ready();
        approval.apply(user, event, oldOption, "first-budget");
        var updated = flow.calculate(user, event, child, 450000);
        assertThat(updated.revisedMonthlyBudgetKrw()).isEqualTo(450000);
        assertThat(updated.proposalStatus()).isEqualTo("PREPARING");
        assertThat(flow.calculate(user, event, child, 450000).reviewId()).isEqualTo(updated.reviewId());
        worker.run(updated.reviewId());
        verify(agent).prepare(updated.reviewId(), plan.withBudget(450000), plans);
        assertThatThrownBy(() -> approval.apply(other, event, oldOption, "obsolete"))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void equalIncreasedAndNegativeAmountsCannotStartAReduction() {
        for (long invalid : List.of(-1L, 500000L, 500001L)) {
            assertThatThrownBy(() -> flow.calculate(user, event, child, invalid))
                    .isInstanceOf(ResponseStatusException.class);
        }
        assertThat(flow.detail(user, event, child).review()).isNull();
    }

    @Test
    void bothValidReductionsBelowGoalRemainAvailable() {
        var first = new Compared(UUID.randomUUID(), comparison.before(),
                Map.of("S", 300000L, "F", 100000L), comparison.current(),
                new Projection(400000, 2920000, 80000), 0);
        var second = new Compared(UUID.randomUUID(), comparison.before(),
                Map.of("S", 280000L, "F", 120000L), comparison.current(),
                new Projection(400000, 2960000, 40000), 0);
        data.comparison(first.simulationId(), plan, 400000);
        data.comparison(second.simulationId(), plan, 400000);
        var review = flow.calculate(user, event, child, 400000);
        when(agent.prepare(review.reviewId(), plan.withBudget(400000), plans)).thenReturn(List.of(
                new Candidate(first, "첫 비교", null), new Candidate(second, "재비교", null)));

        worker.run(review.reviewId());

        var detail = flow.detail(user, event, child);
        assertThat(detail.review().proposalStatus()).isEqualTo("READY");
        assertThat(detail.options()).extracting(option -> option.comparison().proposed().shortfallKrw())
                .containsExactlyInAnyOrder(80000L, 40000L);
    }

    @Test
    void failureAndEmptyOptionsAreDistinct() {
        var review = flow.calculate(user, event, child, 400000);
        when(agent.prepare(any(), any(), any()))
                .thenThrow(new IllegalStateException("unavailable"))
                .thenReturn(List.of());
        worker.run(review.reviewId());
        assertThat(flow.detail(user, event, child).review().proposalStatus()).isEqualTo("FAILED");
        flow.calculate(user, event, child, 400000);
        worker.run(review.reviewId());
        assertThat(flow.detail(user, event, child).review().proposalStatus())
                .isEqualTo("NO_OPTIONS");
    }
}
