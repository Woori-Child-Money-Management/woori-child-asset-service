package com.woori.childasset.planreview;

import com.woori.childasset.family.api.FamilyAccessApi;
import com.woori.childasset.family.api.FamilyPermission;
import com.woori.childasset.householdfinance.analysis.AnalysisDraft;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisController;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService;
import com.woori.childasset.householdfinance.analysis.LocalAnalysisPeriod;
import com.woori.childasset.householdfinance.analysis.LocalAnalysisPeriodController;
import com.woori.childasset.householdfinance.dashboard.Dashboard.*;
import com.woori.childasset.householdfinance.dashboard.DashboardQueryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.woori.childasset.householdfinance.collection.FinanceCollectionService.Availability.NORMAL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LocalFollowUpDemoTest {
    private final FinanceAnalysisService finance = mock(FinanceAnalysisService.class);
    private final FamilyAccessApi families = mock(FamilyAccessApi.class);
    private final DashboardQueryService dashboards = mock(DashboardQueryService.class);
    private final LocalAnalysisPeriod period = new LocalAnalysisPeriod();
    private final LocalFollowUpDemo demo = new LocalFollowUpDemo(finance, period, families, dashboards, false);
    private final UUID actor = UUID.randomUUID(), family = UUID.randomUUID(), request = UUID.randomUUID();
    private final UUID baselineId = UUID.randomUUID(), draftId = UUID.randomUUID(), eventId = UUID.randomUUID();
    private final List<YearMonth> baselineMonths = List.of(YearMonth.of(2025, 10), YearMonth.of(2025, 11), YearMonth.of(2025, 12));
    private final List<YearMonth> months = List.of(YearMonth.of(2026, 1), YearMonth.of(2026, 2), YearMonth.of(2026, 3));
    private final FinanceAnalysisConfirmation.ConfirmedAnalysis confirmed = confirmed(draftId, months);

    @BeforeEach
    void prepareDashboard() {
        when(finance.latestConfirmed(actor, family)).thenReturn(Optional.of(confirmed(baselineId, baselineMonths)));
        when(dashboards.household(actor, family)).thenReturn(home(baselineId, baselineMonths, null));
    }

    @Test
    void startsJanuaryToMarchAndConfirmsThroughTheExistingAnalysisApi() {
        when(finance.start(eq(actor), eq(family), any(), eq(true))).thenAnswer(call -> {
            var clock = period.clock(Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
            assertThat(clock.instant()).isEqualTo(Instant.parse("2026-04-01T01:00:00Z"));
            return draft(List.of());
        });
        when(finance.confirm(eq(actor), eq(family), any(), any())).thenReturn(confirmed);

        var result = demo.run(actor, family, request);

        assertThat(result).isEqualTo(new LocalFollowUpDemo.Result(
                LocalFollowUpDemo.Status.COMPLETED, draftId, months, null, null));
        verify(families).requirePermission(actor, family, FamilyPermission.APPROVE_PLAN);
        verify(finance).confirm(eq(actor), eq(family), any(),
                eq(FinanceAnalysisConfirmation.Intent.of(draftId, 1, List.of(), false)));
    }

    @Test
    void stopsForManualReviewWithoutConfirming() {
        var group = new AnalysisDraft.ReviewGroup(UUID.randomUUID(), AnalysisDraft.Category.FIXED_EXPENSE,
                "확인할 거래", AnalysisDraft.Classification.REVIEW_REQUIRED,
                AnalysisDraft.DecisionMode.INCLUDE_OR_EXCLUDE, List.of(), 1, 50_000L, null);
        when(finance.start(eq(actor), eq(family), any(), eq(true))).thenReturn(draft(List.of(group)));

        var result = demo.run(actor, family, request);

        assertThat(result.status()).isEqualTo(LocalFollowUpDemo.Status.REVIEW_REQUIRED);
        assertThat(result.analysisId()).isEqualTo(draftId);
        verify(finance, never()).confirm(any(), any(), any(), any());
    }

    @Test
    void explicitDemoPresetConfirmsOnlyTheMatchingTeamFixture() {
        var groups = teamFixtureGroups();
        when(finance.start(eq(actor), eq(family), any(), eq(true))).thenReturn(draft(groups));
        when(finance.confirm(eq(actor), eq(family), any(), any())).thenReturn(confirmed);
        var enabledDemo = new LocalFollowUpDemo(finance, period, families, dashboards, true);

        var result = enabledDemo.run(actor, family, request);

        assertThat(result.status()).isEqualTo(LocalFollowUpDemo.Status.COMPLETED);
        var decisions = groups.subList(2, groups.size()).stream().map(group ->
                new FinanceAnalysisConfirmation.Selection(group.groupId(),
                        group.label().equals("정기 생활서비스")
                                ? FinanceAnalysisConfirmation.Action.EXCLUDE : FinanceAnalysisConfirmation.Action.INCLUDE))
                .toList();
        verify(finance).confirm(eq(actor), eq(family), any(),
                eq(FinanceAnalysisConfirmation.Intent.of(draftId, 1, decisions, false)));
    }

    @Test
    void disablesAutomaticReviewWhenTheTeamFixtureDoesNotMatch() {
        var groups = teamFixtureGroups();
        groups.removeLast();
        when(finance.start(eq(actor), eq(family), any(), eq(true))).thenReturn(draft(groups));
        var enabledDemo = new LocalFollowUpDemo(finance, period, families, dashboards, true);

        assertThat(enabledDemo.run(actor, family, request).status())
                .isEqualTo(LocalFollowUpDemo.Status.REVIEW_REQUIRED);
        verify(finance, never()).confirm(any(), any(), any(), any());
    }

    private List<AnalysisDraft.ReviewGroup> teamFixtureGroups() {
        var groups = new java.util.ArrayList<AnalysisDraft.ReviewGroup>();
        groups.add(new AnalysisDraft.ReviewGroup(UUID.randomUUID(), AnalysisDraft.Category.INCOME, "육아휴직",
                AnalysisDraft.Classification.INCLUDED, AnalysisDraft.DecisionMode.INCLUDE_OR_EXCLUDE,
                List.of("RECURRING_KEYWORD"), 3, 7_500_000L, null));
        groups.add(new AnalysisDraft.ReviewGroup(UUID.randomUUID(), AnalysisDraft.Category.FIXED_EXPENSE, "카드대금",
                AnalysisDraft.Classification.EXCLUDED, AnalysisDraft.DecisionMode.LOCKED,
                List.of("CARD_DUPLICATE"), 3, 2_630_000L, null));
        for (int i = 0; i < 3; i++) groups.add(expense("주거비", "UNKNOWN_ORIGIN", 1, 1_800_000L));
        groups.add(expense("정기 생활서비스", "PARTIAL_MATCH", 3, 1_800_000L));
        groups.add(expense("육아용품 정기배송", "PARTIAL_MATCH", 3, 830_000L));
        return groups;
    }

    private AnalysisDraft.ReviewGroup expense(String label, String reason, int count, long total) {
        return new AnalysisDraft.ReviewGroup(UUID.randomUUID(), AnalysisDraft.Category.FIXED_EXPENSE, label,
                AnalysisDraft.Classification.REVIEW_REQUIRED, AnalysisDraft.DecisionMode.INCLUDE_OR_EXCLUDE,
                List.of(reason), count, total, null);
    }

    @Test
    void reusesConfirmedPeriodAndReadsTheEventFromTheDashboardApi() {
        when(finance.latestConfirmed(actor, family)).thenReturn(Optional.of(confirmed));
        when(dashboards.household(actor, family)).thenReturn(home(draftId, months,
                new ReviewEvent(eventId, Direction.DECREASE, "OPEN", months.getLast())));

        assertThat(demo.run(actor, family, request).eventId()).isEqualTo(eventId);
        verify(finance, never()).start(any(), any(), any(), anyBoolean());
        verify(finance, never()).confirm(any(), any(), any(), any());
    }

    @Test
    void onlyExplicitDemoModeDispatchesToBe4OnTheSharedPath() throws Exception {
        var followUp = mock(LocalFollowUpDemo.class);
        when(followUp.run(actor, family, request)).thenReturn(new LocalFollowUpDemo.Result(
                LocalFollowUpDemo.Status.COMPLETED, draftId, months, eventId, null));
        var existing = new LocalAnalysisPeriodController(mock(FinanceAnalysisController.class), period,
                Clock.fixed(Instant.parse("2026-12-04T01:00:00Z"), ZoneOffset.UTC),
                Instant.parse("2027-03-04T01:00:00Z"));
        var mvc = MockMvcBuilders.standaloneSetup(existing, new LocalFollowUpDemoController(followUp)).build();
        String path = "/api/v1/families/" + family + "/demo-finance-analyses";

        mvc.perform(post(path).principal(actor::toString).header("Idempotency-Key", request)
                .contentType(MediaType.APPLICATION_JSON).content("{\"period\":\"FOLLOW_UP\"}"))
                .andExpect(status().isOk());
        verifyNoInteractions(followUp);

        mvc.perform(post(path).param("mode", "be4-follow-up").principal(actor::toString)
                .header("Idempotency-Key", request)).andExpect(status().isOk());
        verify(followUp).run(actor, family, request);
    }

    private FinanceAnalysisConfirmation.ConfirmedAnalysis confirmed(UUID id, List<YearMonth> periodMonths) {
        return new FinanceAnalysisConfirmation.ConfirmedAnalysis(id, family, "CONFIRMED", NORMAL, periodMonths,
                new AnalysisDraft.ScopeSummary(1, false), 1_000_000, 576_667, 423_333, Instant.EPOCH, null);
    }

    private Household home(UUID analysisId, List<YearMonth> periodMonths, ReviewEvent event) {
        var plan = new ChildPlanCard(UUID.randomUUID(), "시연 자녀", null, UUID.randomUUID(), 1, 500_000L, null);
        var summary = new FinanceSummary(analysisId, periodMonths, Instant.EPOCH, 1_000_000, 576_667, 423_333);
        return new Household(summary, 500_000, -76_667, true, List.of(plan), event);
    }

    private FinanceAnalysisService.Draft draft(List<AnalysisDraft.ReviewGroup> groups) {
        return new FinanceAnalysisService.Draft(new AnalysisDraft(draftId, family, 1, NORMAL, months,
                new AnalysisDraft.ScopeSummary(1, false), groups, List.of(), null, List.of(), List.of()));
    }
}
