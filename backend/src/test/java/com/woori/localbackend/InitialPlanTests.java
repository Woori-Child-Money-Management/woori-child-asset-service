package com.woori.localbackend;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.woori.childasset.householdfinance.analysis.AnalysisDraft.ScopeSummary;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.ConfirmedAnalysis;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Availability;
import com.woori.childasset.householdfinance.goal.ChildRepository.ChildSummary;
import com.woori.childasset.householdfinance.goal.GoalStore.CurrentPlans;
import com.woori.childasset.householdfinance.goal.InitialPlanController;
import com.woori.childasset.householdfinance.goal.InitialPlanService;
import com.woori.childasset.householdfinance.goal.InitialPlanService.FamilyAccess;

import tools.jackson.databind.json.JsonMapper;

class InitialPlanTests {
    private static final UUID FAMILY = UUID.randomUUID();
    private static final UUID HOST = UUID.randomUUID();
    private static final UUID INVITED = UUID.randomUUID();
    private static final UUID CHILD = UUID.randomUUID();
    private static final UUID ANALYSIS = UUID.randomUUID();
    private static final String PATH = "/api/v1/families/" + FAMILY + "/initial-plans";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-31T01:00:00Z"), ZoneId.of("Asia/Seoul"));
    private static final String BODY = """
            {"child":{"displayName":" 시연 ","birthDate":"2020-05-10"},
             "goal":{"goalName":" 교육비 ","targetAmountKrw":10000,"durationMonths":1,"monthlyBudgetKrw":10000}}
            """;
    private final FinanceAnalysisService finance = mock(FinanceAnalysisService.class);
    private final AtomicBoolean failSave = new AtomicBoolean();
    private final InMemoryGoals store = new InMemoryGoals(FAMILY,
            new ChildSummary(CHILD, "등록 자녀", LocalDate.of(2020, 1, 1)), save -> {
                if (failSave.get()) {
                    throw new DataAccessResourceFailureException("test write failure");
                }
            });
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final AtomicReference<Instant> now = new AtomicReference<>(CLOCK.instant());
    private final AtomicReference<Set<UUID>> guardians = new AtomicReference<>(Set.of(HOST, INVITED));
    private final CurrentPlans plans = mock(CurrentPlans.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        var confirmed = new ConfirmedAnalysis(ANALYSIS, FAMILY, "CONFIRMED", Availability.NORMAL, List.of(),
                new ScopeSummary(2, false), 20_000, 600, 19_400, CLOCK.instant(), null);
        when(finance.latestConfirmed(HOST, FAMILY)).thenReturn(Optional.of(confirmed));
        when(finance.latestConfirmed(INVITED, FAMILY)).thenReturn(Optional.of(confirmed));
        when(plans.find(any(), any())).thenAnswer(call -> store.find(call.getArgument(0), call.getArgument(1)));
        var service = new InitialPlanService((actor, family, action) -> FAMILY.equals(family)
                ? new FamilyAccess(HOST, guardians.get()) : null, finance, store, plans, store,
                Clock.tick(new Clock() {
                    @Override public ZoneId getZone() { return CLOCK.getZone(); }
                    @Override public Clock withZone(ZoneId zone) { return Clock.fixed(instant(), zone); }
                    @Override public Instant instant() { return now.get(); }
                }, Duration.ofMillis(1)));
        mvc = MockMvcBuilders.standaloneSetup(new InitialPlanController(service, mapper)).build();
    }

    @Test
    void draftCreationAndEditingAreVersionedAndStayOutOfRegisteredChildren() throws Exception {
        UUID key = UUID.randomUUID();
        var created = mvc.perform(post(PATH).principal(HOST::toString).contentType("application/json")
                .header("Idempotency-Key", key).content(BODY)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.child.displayName").value("시연"))
                .andExpect(jsonPath("$.data.goal.goalName").value("교육비"))
                .andExpect(jsonPath("$.data.targetDate").value("2026-02-28"))
                .andExpect(jsonPath("$.data.budget.remainingKrw").value(19400))
                .andExpect(jsonPath("$.data.budget.overBudget").value(false)).andReturn();
        var ref = mapper.readTree(created.getResponse().getContentAsString()).at("/data/compositionRef").asString();
        var url = PATH + "/" + ref;
        mvc.perform(get(url).principal(INVITED::toString)).andExpect(status().isOk());
        var edit = """
                {"expectedDraftVersion":1,"goal":{"durationMonths":2}}
                """;
        mvc.perform(patch(url).principal(INVITED::toString).contentType("application/json").content(edit))
                .andExpect(status().isForbidden());
        mvc.perform(patch(url).principal(HOST::toString).contentType("application/json").content(edit))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.draftVersion").value(2))
                .andExpect(jsonPath("$.data.targetDate").value("2026-03-31"));
        mvc.perform(patch(url).principal(HOST::toString).contentType("application/json").content(edit))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REVISION_CONFLICT"));
        mvc.perform(post(PATH).principal(HOST::toString).contentType("application/json")
                .header("Idempotency-Key", key).content(BODY)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.compositionRef").value(ref)).andExpect(jsonPath("$.data.draftVersion").value(1));
        mvc.perform(post(PATH).principal(HOST::toString).contentType("application/json")
                .header("Idempotency-Key", key).content(BODY.replace("10000", "20000")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        assertEquals(List.of(CHILD), store.findRegisteredByFamilyId(FAMILY).stream().map(ChildSummary::childId).toList());
    }

    @Test
    void creationRequiresLeaderAnalysisAndIntegralRangeCheckedInputs() throws Exception {
        mvc.perform(post(PATH).principal(INVITED::toString).contentType("application/json")
                .header("Idempotency-Key", UUID.randomUUID()).content(BODY)).andExpect(status().isForbidden());
        for (String payload : List.of(BODY.replace("10000", "10000.5"), BODY.replace("10000", "9999"),
                BODY.replace("2020-05-10", "2099-01-01"))) {
            mvc.perform(post(PATH).principal(HOST::toString).contentType("application/json")
                    .header("Idempotency-Key", UUID.randomUUID()).content(payload)).andExpect(status().isBadRequest());
        }
        when(finance.latestConfirmed(HOST, FAMILY)).thenReturn(Optional.empty());
        mvc.perform(post(PATH).principal(HOST::toString).contentType("application/json")
                .header("Idempotency-Key", UUID.randomUUID()).content(BODY)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NO_ACCESSIBLE_CONFIRMED"));
    }

    @Test
    void limitsDraftBudgetToRemainingAmountAfterConfirmedContributions() throws Exception {
        guardians.set(Set.of(HOST));
        UUID first = createDraft();
        confirm(first, InMemoryGoals.simulationId(first, 1), HOST, UUID.randomUUID()).andExpect(status().isCreated());
        mvc.perform(post(PATH).principal(HOST::toString).contentType("application/json")
                        .header("Idempotency-Key", UUID.randomUUID())
                        .content(BODY.replace("\"monthlyBudgetKrw\":10000", "\"monthlyBudgetKrw\":10001")))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("BUDGET_EXCEEDED"))
                .andExpect(jsonPath("$.details.remainingKrw").value(10000));

        UUID second = createDraft();
        String url = PATH + "/" + second;
        mvc.perform(patch(url).principal(HOST::toString).contentType("application/json")
                        .content("{\"expectedDraftVersion\":1,\"goal\":{\"monthlyBudgetKrw\":10001}}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("BUDGET_EXCEEDED"))
                .andExpect(jsonPath("$.details.remainingKrw").value(10000));
        mvc.perform(get(url).principal(HOST::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.goal.monthlyBudgetKrw").value(10000))
                .andExpect(jsonPath("$.data.draftVersion").value(1));
    }

    @Test
    void appliesOnlyAfterTwoDistinctConfirmationsAndReplaysWithoutDuplicates() throws Exception {
        UUID ref = createDraft();
        UUID simulation = InMemoryGoals.simulationId(ref, 1);
        confirm(ref, simulation, INVITED, UUID.randomUUID()).andExpect(status().is(422));
        confirm(ref, simulation, HOST, UUID.randomUUID()).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.approvalStatus").value("PENDING"));
        confirm(ref, simulation, HOST, UUID.randomUUID()).andExpect(status().isOk());
        assertEquals(1, store.findRegisteredByFamilyId(FAMILY).size());
        confirm(ref, UUID.randomUUID(), INVITED, UUID.randomUUID()).andExpect(status().is(422));

        UUID key = UUID.randomUUID();
        var first = confirm(ref, simulation, INVITED, key).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.approvalStatus").value("APPLIED")).andReturn();
        var replay = confirm(ref, simulation, INVITED, key).andExpect(status().isCreated()).andReturn();
        assertEquals(mapper.readTree(first.getResponse().getContentAsString()),
                mapper.readTree(replay.getResponse().getContentAsString()));
        assertEquals(2, store.findRegisteredByFamilyId(FAMILY).size());
        mvc.perform(get(PATH + "/" + ref).principal(HOST::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.budget.householdMonthlyContributionKrw").value(9400));
    }

    @Test
    void expiresAtSeventyTwoHoursAndPermitsLeaderToRestartWithNewKey() throws Exception {
        UUID ref = createDraft();
        UUID simulation = InMemoryGoals.simulationId(ref, 1);
        UUID key = UUID.randomUUID();
        confirm(ref, simulation, HOST, key).andExpect(status().isOk());
        now.set(CLOCK.instant().plus(Duration.ofHours(72)));
        confirm(ref, simulation, INVITED, UUID.randomUUID()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("APPROVAL_EXPIRED"));
        confirm(ref, simulation, HOST, key).andExpect(status().isConflict());
        confirm(ref, simulation, HOST, UUID.randomUUID()).andExpect(status().isOk());
        confirm(ref, simulation, INVITED, UUID.randomUUID()).andExpect(status().isCreated());
    }

    @Test
    void blocksFinalApplicationAfterAccessLossAndInvalidatesApprovalOnEdit() throws Exception {
        UUID ref = createDraft();
        UUID simulation = InMemoryGoals.simulationId(ref, 1);
        confirm(ref, simulation, HOST, UUID.randomUUID()).andExpect(status().isOk());
        var original = finance.latestConfirmed(HOST, FAMILY);
        when(finance.latestConfirmed(HOST, FAMILY)).thenReturn(Optional.empty());
        confirm(ref, simulation, INVITED, UUID.randomUUID()).andExpect(status().isConflict());
        assertEquals(1, store.findRegisteredByFamilyId(FAMILY).size());
        when(finance.latestConfirmed(HOST, FAMILY)).thenReturn(original);
        mvc.perform(patch(PATH + "/" + ref).principal(HOST::toString).contentType("application/json")
                .content("{\"expectedDraftVersion\":1,\"goal\":{\"durationMonths\":2}}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.approvalStatus").value("NONE"));
        confirm(ref, simulation, INVITED, UUID.randomUUID()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REVISION_CONFLICT"));
    }

    @Test
    void immediatelyAppliesForVerifiedSoloGuardianAndReusesExistingChild() throws Exception {
        guardians.set(Set.of(HOST));
        var existing = BODY.replace("{\"child\":{\"displayName\":\" 시연 \",\"birthDate\":\"2020-05-10\"}",
                "{\"existingChildId\":\"" + CHILD + "\"");
        UUID ref = createDraft(existing);
        confirm(ref, InMemoryGoals.simulationId(ref, 1), HOST, UUID.randomUUID()).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.childId").value(CHILD.toString()));
        assertEquals(1, store.findRegisteredByFamilyId(FAMILY).size());
        mvc.perform(post(PATH).principal(HOST::toString).contentType("application/json")
                .header("Idempotency-Key", UUID.randomUUID()).content(existing)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACTIVE_GOAL_EXISTS"));
    }

    @Test
    void rollsBackAfterInitialWriteAndAllowsRetryWithTheSameKey() throws Exception {
        UUID ref = createDraft();
        UUID simulation = InMemoryGoals.simulationId(ref, 1);
        confirm(ref, simulation, HOST, UUID.randomUUID()).andExpect(status().isOk());
        UUID key = UUID.randomUUID();
        failSave.set(true);
        confirm(ref, simulation, INVITED, key).andExpect(status().isServiceUnavailable());
        assertEquals(1, store.findRegisteredByFamilyId(FAMILY).size());
        mvc.perform(get(PATH + "/" + ref).principal(HOST::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.approvalStatus").value("PENDING"))
                .andExpect(jsonPath("$.data.budget.householdMonthlyContributionKrw").value(0));

        failSave.set(false);
        confirm(ref, simulation, INVITED, key).andExpect(status().isCreated());
        assertEquals(2, store.findRegisteredByFamilyId(FAMILY).size());
    }

    @Test
    void readsAndDeactivatesGoalsWithoutRemovingChildrenOrCarryingOverPlans() throws Exception {
        guardians.set(Set.of(HOST));
        String activeUrl = "/api/v1/children/" + CHILD + "/goals/active";
        mvc.perform(get(activeUrl).principal(HOST::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.goal").value(org.hamcrest.Matchers.nullValue()));
        String existing = "{\"existingChildId\":\"" + CHILD + "\",\"goal\":"
                + mapper.readTree(BODY).get("goal") + "}";
        UUID ref = createDraft(existing);
        var applied = confirm(ref, InMemoryGoals.simulationId(ref, 1), HOST, UUID.randomUUID())
                .andExpect(status().isCreated()).andReturn();
        var result = mapper.readTree(applied.getResponse().getContentAsString()).get("data");
        String goalId = result.get("goalId").asString();
        String oldPlanId = result.get("planId").asString();
        String deleteUrl = "/api/v1/goals/" + goalId;

        mvc.perform(get(activeUrl).principal(HOST::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.goal.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.goal.monthlyBudgetKrw").value(10000))
                .andExpect(jsonPath("$.data.currentPlan.confirmedMonthlyContributionKrw").value(9400));
        now.set(Instant.parse("2026-04-01T00:00:00Z"));
        mvc.perform(get(activeUrl).principal(HOST::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.goal.expired").value(true))
                .andExpect(jsonPath("$.data.currentPlan.planId").value(oldPlanId));
        guardians.set(Set.of(HOST, INVITED));
        mvc.perform(delete(deleteUrl).principal(INVITED::toString)).andExpect(status().isForbidden());
        mvc.perform(get(activeUrl).principal(UUID.randomUUID()::toString)).andExpect(status().isForbidden());

        mvc.perform(delete(deleteUrl).principal(HOST::toString)).andExpect(status().isNoContent());
        mvc.perform(delete(deleteUrl).principal(HOST::toString)).andExpect(status().isNoContent());
        mvc.perform(get(activeUrl).principal(HOST::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.goal").value(org.hamcrest.Matchers.nullValue()));
        assertEquals(1, store.findRegisteredByFamilyId(FAMILY).size());
        var nextRef = createDraft(existing);
        mvc.perform(get(PATH + "/" + nextRef).principal(HOST::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.budget.householdMonthlyContributionKrw").value(0));
        guardians.set(Set.of(HOST));
        confirm(nextRef, InMemoryGoals.simulationId(nextRef, 1), HOST, UUID.randomUUID())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.planId").value(org.hamcrest.Matchers.not(oldPlanId)));
    }

    @Test
    void distinguishesMissingPlanFromPlanLookupFailure() throws Exception {
        guardians.set(Set.of(HOST));
        UUID ref = createDraft();
        var applied = confirm(ref, InMemoryGoals.simulationId(ref, 1), HOST, UUID.randomUUID())
                .andExpect(status().isCreated()).andReturn();
        var result = mapper.readTree(applied.getResponse().getContentAsString()).get("data");
        var goal = UUID.fromString(result.get("goalId").asString());
        String activeUrl = "/api/v1/children/" + result.get("childId").asString() + "/goals/active";
        when(plans.find(FAMILY, goal)).thenReturn(Optional.empty());
        mvc.perform(get(activeUrl).principal(HOST::toString)).andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("DATA_CONFLICT"));
        when(plans.find(FAMILY, goal)).thenThrow(new DataAccessResourceFailureException("test lookup error"));
        mvc.perform(get(activeUrl).principal(HOST::toString)).andExpect(status().isServiceUnavailable());
    }

    @Test
    void competingDraftsCannotActivateTwoGoalsForTheSameChild() throws Exception {
        guardians.set(Set.of(HOST));
        String existing = "{\"existingChildId\":\"" + CHILD + "\",\"goal\":"
                + mapper.readTree(BODY).get("goal") + "}";
        UUID first = createDraft(existing);
        UUID second = createDraft(existing);
        var start = new CountDownLatch(1);
        try (var tasks = Executors.newVirtualThreadPerTaskExecutor()) {
            var firstStatus = tasks.submit(() -> {
                start.await();
                return confirm(first, InMemoryGoals.simulationId(first, 1), HOST, UUID.randomUUID())
                        .andReturn().getResponse().getStatus();
            });
            var secondStatus = tasks.submit(() -> {
                start.await();
                return confirm(second, InMemoryGoals.simulationId(second, 1), HOST, UUID.randomUUID())
                        .andReturn().getResponse().getStatus();
            });
            start.countDown();
            assertEquals(Set.of(201, 409), Set.of(firstStatus.get(5, TimeUnit.SECONDS),
                    secondStatus.get(5, TimeUnit.SECONDS)));
        }
        assertEquals(1, (int) store.inFamily(FAMILY, state -> state.activeGoals().size()));
    }

    private UUID createDraft() throws Exception {
        return createDraft(BODY);
    }

    private UUID createDraft(String body) throws Exception {
        var result = mvc.perform(post(PATH).principal(HOST::toString).contentType("application/json")
                .header("Idempotency-Key", UUID.randomUUID()).content(body)).andExpect(status().isCreated()).andReturn();
        return UUID.fromString(mapper.readTree(result.getResponse().getContentAsString())
                .at("/data/compositionRef").asString());
    }

    private org.springframework.test.web.servlet.ResultActions confirm(UUID ref, UUID simulation, UUID actor, UUID key)
            throws Exception {
        return mvc.perform(post(PATH + "/" + ref + "/confirmations").principal(actor::toString)
                .contentType("application/json").header("Idempotency-Key", key)
                .content("{\"expectedDraftVersion\":1,\"simulationId\":\"" + simulation + "\"}"));
    }
}
