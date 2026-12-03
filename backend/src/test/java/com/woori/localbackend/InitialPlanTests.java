package com.woori.localbackend;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.woori.childasset.householdfinance.analysis.AnalysisDraft.ScopeSummary;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisConfirmation.ConfirmedAnalysis;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Availability;
import com.woori.childasset.householdfinance.goal.ChildRepository.ChildSummary;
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
    private final InMemoryGoals store = new InMemoryGoals(FAMILY, new ChildSummary(CHILD, "등록 자녀", LocalDate.of(2020, 1, 1)));
    private final JsonMapper mapper = JsonMapper.builder().build();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        var confirmed = new ConfirmedAnalysis(ANALYSIS, FAMILY, "CONFIRMED", Availability.NORMAL, List.of(),
                new ScopeSummary(2, false), 0, 200, -200, CLOCK.instant(), null);
        when(finance.latestConfirmed(HOST, FAMILY)).thenReturn(Optional.of(confirmed));
        when(finance.latestConfirmed(INVITED, FAMILY)).thenReturn(Optional.of(confirmed));
        var service = new InitialPlanService((actor, family) -> FAMILY.equals(family)
                ? new FamilyAccess(HOST, Set.of(HOST, INVITED)) : null, finance, store, store, CLOCK);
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
                .andExpect(jsonPath("$.data.budget.remainingKrw").value(-200))
                .andExpect(jsonPath("$.data.budget.overBudget").value(true)).andReturn();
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
}
