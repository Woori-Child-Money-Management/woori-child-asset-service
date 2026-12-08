package com.woori.childasset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.woori.childasset.planreview.*;
import com.woori.childasset.planreview.adjustment.AdditionalProductLookupTool;
import com.woori.childasset.planreview.adjustment.SavingsReviewAgent;
import com.woori.childasset.planreview.integration.ReviewPartners.*;
import com.woori.childasset.planreview.notification.ChangeNotificationService;
import com.woori.childasset.planreview.notification.MonthlyCapacityDetector.*;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.YearMonth;
import java.util.*;

@Tag("integration")
@EnabledIfEnvironmentVariable(named = "BE4_TEST_LOCAL_MODEL", matches = "true")
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {"be4.review.poll-ms=150", "be4.push.poll-delay-ms=3600000"})
class LocalModelIntegrationTest {
    @Autowired ChangeNotificationService signals;
    @Autowired ReviewWorkflow flow;
    @Autowired ApprovalService approval;
    @Autowired JdbcTemplate db;
    @MockitoBean Access permissions;
    @MockitoBean Planning planning;

    @Autowired SavingsReviewAgent agent;

    @Test
    void increaseToolUsesRemainingBudgetAndReturnsOnlyPartnerResults() {
        Plan plan = new SavingsReviewAgentTest().plan;
        var request = new AdditionalProductLookupTool.Request(plan.planId(), plan.revisionNo(), 30000, 9);
        var source = mock(AdditionalProductLookupTool.CandidateSource.class);
        var ranked = List.of(
                new AdditionalProductLookupTool.Candidate("S2", "모의 자유적금", "납입 유연성 우선"),
                new AdditionalProductLookupTool.Candidate("S1", "모의 정기적금", "월 3만 원, 9개월 만기"));
        when(source.find(request)).thenReturn(ranked).thenReturn(List.of());

        assertThat(agent.lookupForIncrease(plan, false, 50000, 20000, 9, source)).isEmpty();
        assertThat(agent.lookupForIncrease(plan, true, 50000, 50000, 9, source)).isEmpty();
        verifyNoInteractions(source);
        assertThat(agent.lookupForIncrease(plan, true, 50000, 20000, 9, source))
                .containsExactlyElementsOf(ranked);
        assertThat(agent.lookupForIncrease(plan, true, 50000, 20000, 9, source)).isEmpty();
        verify(source, times(2)).find(request);
    }

    @Test
    void confirmedMonthsThroughRealToolCallsAndOwnerApproval() {
        var inputs = new SavingsReviewAgentTest();
        inputs.givenBalance(2720000);
        Plan plan = inputs.plan;
        UUID family = UUID.randomUUID(), parent = UUID.randomUUID(), second = UUID.randomUUID();
        var data = new PlanReviewTestData(db);
        UUID baselineId = UUID.randomUUID();
        data.baseline(family, baselineId, 500000, parent, second);
        data.initialPlan(family, plan.withBudget(500000));
        when(permissions.currentApprovers(family, plan.childId()))
                .thenReturn(Set.of(parent, second));
        when(planning.current(family, plan.childId())).thenReturn(plan.withBudget(500000));
        when(planning.conditions(plan)).thenAnswer(inv -> inputs.partner.conditions(plan));
        when(planning.compare(eq(plan), anyMap()))
                .thenAnswer(inv -> {
                    var result = inputs.partner.compare(plan, inv.getArgument(1));
                    result.ifPresent(comparison ->
                            data.comparison(comparison.simulationId(), plan, comparison.proposed().monthlyKrw()));
                    return result;
                });
        when(planning.apply(eq(family), eq(plan.withBudget(500000)), any(), anySet()))
                .thenAnswer(invocation -> {
                    Compared selected = invocation.getArgument(2);
                    assertThat(db.update("""
                            UPDATE plan_revisions SET is_current=FALSE,current_plan_key=NULL
                            WHERE plan_id=? AND revision_no=? AND is_current=TRUE
                            """, plan.planId().toString(), plan.revisionNo())).isOne();
                    data.revision(plan, selected.simulationId(), 2, selected.proposed().monthlyKrw(), true);
                    return 2;
                });
        var march = YearMonth.of(2026, 3);
        var signal =
                new ChangeNotificationService.ConfirmedMonth(
                        family,
                        "scope",
                        baselineId,
                        new Baseline(march.minusMonths(3), 500000),
                        march,
                        true);
        Map<YearMonth, MonthlyValue> months =
                Map.of(
                        march.minusMonths(2),
                        new MonthlyValue(450000, true),
                        march.minusMonths(1),
                        new MonthlyValue(420000, true),
                        march,
                        new MonthlyValue(400000, true));
        UUID event = signals.onMonthlyCapacityConfirmed(signal, months::get).orElseThrow();
        assertThat(
                        db.queryForObject(
                                "SELECT status FROM push_deliveries WHERE event_id=?",
                                String.class,
                                event.toString()))
                .isEqualTo("ACCEPTED");
        signals.onMonthlyCapacityConfirmed(signal, months::get);
        assertThat(flow.detail(parent, event, null).review()).isNull();
        assertThat(flow.detail(parent, event, plan.childId()).review()).isNull();
        verify(planning, never()).conditions(any());
        verify(planning, never()).compare(any(), anyMap());
        assertThat(flow.calculate(parent, event, plan.childId(), 400000).proposalStatus()).isEqualTo("PREPARING");
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(120))
                .untilAsserted(() -> assertThat(db.queryForList(
                        "SELECT status FROM plan_reviews WHERE event_id=?",String.class,event.toString()))
                        .containsExactly("READY"));
        verify(planning, never()).apply(any(),any(),any(),anySet());
        assertThat(flow.active(parent, family).orElseThrow().eventId()).isEqualTo(event);
        var detail = flow.detail(parent, event, plan.childId());
        assertThat(detail.review().proposalStatus()).isEqualTo("READY");
        assertThat(detail.options())
                .extracting(o -> o.comparison().proposed().expectedKrw())
                .containsExactlyInAnyOrder(2920000L, 3020000L);
        // 모델 추천에 따라 순서가 바뀐다. 수익 보완안(전략 2)을 선택해 확정한다.
        var selected = detail.options().stream()
                .filter(o -> o.evidence().comparisonNumber() == 2).findFirst().orElseThrow();
        assertThat(approval.apply(parent, event, selected.optionId(), "first").approvalStatus())
                .isEqualTo("APPLIED");
        verify(planning).apply(family, plan.withBudget(500000), selected.comparison(), Set.of(parent));
        assertThat(flow.active(parent, family)).isEmpty();
        var change = approval.history(parent, plan.goalId(), 10, null).items().getFirst();
        assertThat(change.revisionNo()).isEqualTo(2);
        assertThat(change.comparison().proposed().monthlyKrw()).isEqualTo(400000);
    }
}
