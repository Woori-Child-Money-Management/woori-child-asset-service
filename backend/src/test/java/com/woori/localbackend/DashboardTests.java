package com.woori.localbackend;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.woori.childasset.householdfinance.analysis.AnalysisDraft.ScopeSummary;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.ConfirmedAnalysis;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Availability;
import com.woori.childasset.householdfinance.dashboard.Dashboard.Direction;
import com.woori.childasset.householdfinance.dashboard.Dashboard.ReviewEvent;
import com.woori.childasset.householdfinance.dashboard.DashboardController;
import com.woori.childasset.householdfinance.dashboard.DashboardQueryService;
import com.woori.childasset.householdfinance.dashboard.DashboardQueryService.Access;
import com.woori.childasset.householdfinance.dashboard.DashboardQueryService.BaseForecast;
import com.woori.childasset.householdfinance.dashboard.DashboardQueryService.CurrentPortfolios;
import com.woori.childasset.householdfinance.dashboard.DashboardQueryService.Portfolio;
import com.woori.childasset.householdfinance.dashboard.DashboardQueryService.Product;
import com.woori.childasset.householdfinance.dashboard.DashboardQueryService.ReviewEvents;
import com.woori.childasset.householdfinance.goal.ChildRepository.ChildSummary;
import com.woori.childasset.householdfinance.goal.GoalStore.InitialSave;
import com.woori.childasset.householdfinance.goal.GoalStore.Simulation;
import com.woori.childasset.householdfinance.goal.InitialPlan.Child;
import com.woori.childasset.householdfinance.goal.InitialPlan.Target;

import tools.jackson.databind.json.JsonMapper;

class DashboardTests {
    private static final UUID ACTOR = UUID.randomUUID();
    private static final UUID FAMILY = UUID.randomUUID();
    private static final UUID OTHER_FAMILY = UUID.randomUUID();
    private static final UUID CHILD = UUID.randomUUID();
    private static final UUID GOAL = UUID.randomUUID();
    private static final UUID ANALYSIS = UUID.randomUUID();
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-04-01T00:00:00Z"), ZoneId.of("Asia/Seoul"));
    private static final String PATH = "/api/v1/families/" + FAMILY + "/dashboard";
    private static final String DETAIL = PATH + "/children/" + CHILD;

    private final FinanceAnalysisService finance = mock(FinanceAnalysisService.class);
    private final Access access = mock(Access.class);
    private final CurrentPortfolios portfolios = mock(CurrentPortfolios.class);
    private final ReviewEvents events = mock(ReviewEvents.class);
    private final InMemoryGoals goals = new InMemoryGoals(FAMILY, new ChildSummary(CHILD, "시연 자녀",
            LocalDate.of(2020, 1, 1)));
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        when(access.canRead(ACTOR, FAMILY)).thenReturn(true);
        when(events.findActive(any(), any())).thenReturn(Optional.empty());
        allowAnalysis(FAMILY);
        when(portfolios.findCurrent(any(), any())).thenAnswer(call ->
                goals.findCurrentPortfolio(call.getArgument(0), call.getArgument(1)));
        mvc = MockMvcBuilders.standaloneSetup(new DashboardController(
                new DashboardQueryService(access, finance, goals, portfolios, events, CLOCK))).build();
    }

    @Test
    void sumsCommittedItemsAndShowsAnActiveReviewEvent() throws Exception {
        saveGoal();
        UUID event = UUID.randomUUID();
        when(events.findActive(ACTOR, FAMILY)).thenReturn(Optional.of(
                new ReviewEvent(event, Direction.DECREASE, "OPEN", YearMonth.of(2026, 3))));
        mvc.perform(get(PATH).principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.financeSummary.monthlyAvailableKrw").value(900_000))
                .andExpect(jsonPath("$.data.householdMonthlyContributionKrw").value(940_000))
                .andExpect(jsonPath("$.data.remainingKrw").value(-40_000))
                .andExpect(jsonPath("$.data.overBudget").value(true))
                .andExpect(jsonPath("$.data.children[0].goal.monthlyBudgetKrw").value(1_000_000))
                .andExpect(jsonPath("$.data.children[0].revision").value(1))
                .andExpect(jsonPath("$.data.children[0].forecast.shortfallKrw").value(2_000))
                .andExpect(jsonPath("$.data.children[0].forecast.achievementStatus").value("EXPECTED_SHORTFALL"))
                .andExpect(jsonPath("$.data.activeReviewEvent.eventId").value(event.toString()));
    }

    @Test
    void showsRegisteredChildWithNoActiveGoalAndExcludesDeactivatedGoal() throws Exception {
        saveGoal();
        goals.inFamily(FAMILY, state -> {
            state.deactivate(GOAL, CLOCK.instant());
            return null;
        });
        mvc.perform(get(PATH).principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.children[0].childId").value(CHILD.toString()))
                .andExpect(jsonPath("$.data.children[0].goal").value(nullValue()))
                .andExpect(jsonPath("$.data.householdMonthlyContributionKrw").value(0))
                .andExpect(jsonPath("$.data.activeReviewEvent").value(nullValue()));
        verifyNoInteractions(portfolios);
    }

    @Test
    void distinguishesEmptyFromDeniedAndMissingConfirmation() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).principal(UUID.randomUUID()::toString)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/families/invalid/dashboard").principal(ACTOR::toString)).andExpect(status().isBadRequest());
        when(access.canRead(ACTOR, OTHER_FAMILY)).thenReturn(true);
        String path = "/api/v1/families/" + OTHER_FAMILY + "/dashboard";
        mvc.perform(get(path).principal(ACTOR::toString)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.details.nextAction").value("START_ANALYSIS"));
        allowAnalysis(OTHER_FAMILY);
        mvc.perform(get(path).principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.children").isEmpty())
                .andExpect(jsonPath("$.data.householdMonthlyContributionKrw").value(0));
    }

    @Test
    void rejectsMissingOrMismatchedPlanAndPropagatesDependencyFailure() throws Exception {
        saveGoal();
        var plan = goals.findCurrentPortfolio(FAMILY, GOAL).orElseThrow();
        doReturn(Optional.empty()).when(portfolios).findCurrent(FAMILY, GOAL);
        mvc.perform(get(PATH).principal(ACTOR::toString)).andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("DATA_CONFLICT"));
        doReturn(Optional.of(new Portfolio(UUID.randomUUID(), plan.planId(), plan.revision(), plan.items(),
                plan.forecast()))).when(portfolios).findCurrent(FAMILY, GOAL);
        mvc.perform(get(PATH).principal(ACTOR::toString)).andExpect(status().is(422));
        doReturn(Optional.of(plan)).when(portfolios).findCurrent(FAMILY, GOAL);
        when(events.findActive(ACTOR, FAMILY)).thenThrow(new DataAccessResourceFailureException("test failed"));
        mvc.perform(get(PATH).principal(ACTOR::toString)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    void distinguishesAZeroShortfallFromAnUnavailableForecast() throws Exception {
        saveGoal();
        var plan = goals.findCurrentPortfolio(FAMILY, GOAL).orElseThrow();
        var base = plan.forecast();
        doReturn(Optional.of(withForecast(plan, base.targetAmountKrw(), 0L))).when(portfolios).findCurrent(FAMILY, GOAL);
        mvc.perform(get(PATH).principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.children[0].forecast.achievementStatus").value("EXPECTED_TO_MEET"));
        doReturn(Optional.of(withForecast(plan, null, null))).when(portfolios).findCurrent(FAMILY, GOAL);
        mvc.perform(get(PATH).principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.children[0].forecast.shortfallKrw").value(nullValue()))
                .andExpect(jsonPath("$.data.children[0].forecast.achievementStatus").value("UNAVAILABLE"));
    }

    @Test
    void returnsTheSamePlanVersionAndForecastInTheCardAndDetail() throws Exception {
        saveGoal();
        var mapper = JsonMapper.builder().build();
        var household = mvc.perform(get(PATH).principal(ACTOR::toString)).andExpect(status().isOk()).andReturn();
        var detail = mvc.perform(get(DETAIL).principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.items[0].monthlyAmountKrw").value(600_000))
                .andExpect(jsonPath("$.data.items[0].allocationPercent").value(63.8))
                .andExpect(jsonPath("$.data.items[0].termMonths").value(120))
                .andExpect(jsonPath("$.data.items[0].description").value("시연용 월 적립 상품"))
                .andExpect(jsonPath("$.data.items[0].preferentialTerms").value("시연 우대조건"))
                .andExpect(jsonPath("$.data.items[1].monthlyAmountKrw").value(340_000))
                .andExpect(jsonPath("$.data.items[1].allocationPercent").value(36.2))
                .andExpect(jsonPath("$.data.financeSummary").doesNotExist()).andReturn();
        var card = mapper.readTree(household.getResponse().getContentAsString()).at("/data/children/0");
        var detailBody = mapper.readTree(detail.getResponse().getContentAsString()).get("data");
        for (String field : List.of("childId", "goal", "planId", "revision", "confirmedMonthlyContributionKrw", "forecast")) {
            assertEquals(card.get(field), detailBody.get(field), field);
        }
    }

    @Test
    void hidesChildrenOutsideTheRequestedFamilyAndReturnsEmptyItemsForUnsetGoal() throws Exception {
        mvc.perform(get(DETAIL).principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.goal").value(nullValue()))
                .andExpect(jsonPath("$.data.items").isEmpty());
        when(access.canRead(ACTOR, OTHER_FAMILY)).thenReturn(true);
        allowAnalysis(OTHER_FAMILY);
        mvc.perform(get("/api/v1/families/" + OTHER_FAMILY + "/dashboard/children/" + CHILD)
                .principal(ACTOR::toString)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        when(access.canRead(ACTOR, FAMILY)).thenReturn(true, false);
        mvc.perform(get(DETAIL).principal(ACTOR::toString)).andExpect(status().isForbidden());
        verifyNoInteractions(portfolios, events);
    }

    @Test
    void reflectsTheNewCommittedRevisionAndHandlesZeroContribution() throws Exception {
        saveGoal();
        var original = goals.findCurrentPortfolio(FAMILY, GOAL).orElseThrow();
        var firstProduct = original.items().getFirst();
        var suspended = new Product(firstProduct.productId(), firstProduct.productName(), firstProduct.assetClass(),
                firstProduct.providerName(), 0, firstProduct.termMonths(), firstProduct.description(),
                firstProduct.preferentialTerms());
        mvc.perform(get(DETAIL).principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.revision").value(1));

        var changed = new Portfolio(GOAL, original.planId(), 2, List.of(suspended), original.forecast());
        doReturn(Optional.of(changed)).when(portfolios).findCurrent(FAMILY, GOAL);
        mvc.perform(get(PATH).principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.children[0].revision").value(2))
                .andExpect(jsonPath("$.data.householdMonthlyContributionKrw").value(0));
        mvc.perform(get(DETAIL).principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.revision").value(2))
                .andExpect(jsonPath("$.data.items[0].allocationPercent").value(0.0));
    }

    private static Portfolio withForecast(Portfolio plan, Long expected, Long shortfall) {
        var base = plan.forecast();
        return new Portfolio(plan.goalId(), plan.planId(), plan.revision(), plan.items(),
                new BaseForecast(base.targetAmountKrw(), base.targetDate(), expected, shortfall));
    }

    private void allowAnalysis(UUID family) {
        when(finance.latestConfirmed(ACTOR, family)).thenReturn(Optional.of(new ConfirmedAnalysis(ANALYSIS,
                family, "CONFIRMED", Availability.NORMAL, List.of(YearMonth.of(2026, 3)),
                new ScopeSummary(2, false), 1_900_000, 1_000_000, 900_000, CLOCK.instant(), null)));
    }

    private void saveGoal() {
        var registered = new Child(CHILD, "시연 자녀", LocalDate.of(2020, 1, 1));
        var start = LocalDate.now(CLOCK);
        goals.inFamily(FAMILY, state -> state.saveInitial(new InitialSave(UUID.randomUUID(), 1, ANALYSIS, registered,
                GOAL, new Target(20_000_000L, 120, 1_000_000L, "교육비"), start, start.plusMonths(120), ACTOR, ACTOR,
                CLOCK.instant(), new Simulation(UUID.randomUUID(), 1, 0), UUID.randomUUID(), null)));
    }
}
