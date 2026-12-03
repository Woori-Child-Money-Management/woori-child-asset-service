package com.woori.localbackend;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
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
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AnalysisFailure;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.FailureCode;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Availability;
import com.woori.childasset.householdfinance.goal.ChildController;
import com.woori.childasset.householdfinance.goal.ChildRepository;
import com.woori.childasset.householdfinance.goal.ChildRepository.ChildSummary;
import com.woori.childasset.householdfinance.goal.ChildService;
import com.woori.childasset.householdfinance.goal.ChildService.ChildReadAccess;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ChildControllerTests {
    private static final UUID ACTOR = UUID.randomUUID();
    private static final UUID FAMILY = UUID.randomUUID();
    private static final String PATH = "/api/v1/families/" + FAMILY + "/children";
    private final ChildReadAccess access = mock(ChildReadAccess.class);
    private final FinanceAnalysisService finance = mock(FinanceAnalysisService.class);
    private final ChildRepository children = mock(ChildRepository.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        when(access.allowed(ACTOR, FAMILY)).thenReturn(true);
        mvc = MockMvcBuilders.standaloneSetup(new ChildController(new ChildService(access, finance, children))).build();
    }

    @Test
    void returnsOnlyTheRegisteredChildSummaryForTheRequestedFamily() throws Exception {
        allowConfirmed();
        var child = new ChildSummary(UUID.randomUUID(), "시연 자녀", LocalDate.of(2020, 5, 10));
        when(children.findRegisteredByFamilyId(FAMILY)).thenReturn(List.of(child));

        mvc.perform(get(PATH).principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].childId").value(child.childId().toString()))
                .andExpect(jsonPath("$.data.items[0].displayName").value(child.displayName()))
                .andExpect(jsonPath("$.data.items[0].birthDate").value("2020-05-10"))
                .andExpect(jsonPath("$.data.items[0].familyId").doesNotExist());
    }

    @Test
    void returnsAnEmptyListWhenConfirmedFamilyHasNoRegisteredChildren() throws Exception {
        allowConfirmed();
        when(children.findRegisteredByFamilyId(FAMILY)).thenReturn(List.of());
        mvc.perform(get(PATH).principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty());
    }

    @Test
    void rejectsMissingAuthenticationAndInvalidFamilyIdentifier() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(get("/api/v1/families/invalid/children").principal(ACTOR::toString))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_INPUT"));
        verifyNoInteractions(finance, children);
    }

    @Test
    void rejectsOtherFamiliesBeforeQueryingAnalysisOrChildren() throws Exception {
        mvc.perform(get("/api/v1/families/" + UUID.randomUUID() + "/children").principal(ACTOR::toString))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(finance, children);
    }

    @Test
    void requiresCurrentlyAccessibleConfirmedAnalysisBeforeQueryingChildren() throws Exception {
        when(finance.latestConfirmed(ACTOR, FAMILY)).thenReturn(Optional.empty());
        mvc.perform(get(PATH).principal(ACTOR::toString)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NO_ACCESSIBLE_CONFIRMED"))
                .andExpect(jsonPath("$.details.nextAction").value("START_ANALYSIS"));
        verifyNoInteractions(children);
    }

    @Test
    void distinguishesPermissionAndRepositoryFailuresFromAnEmptyList() throws Exception {
        when(finance.latestConfirmed(ACTOR, FAMILY)).thenThrow(new AnalysisFailure(FailureCode.UPSTREAM_UNAVAILABLE));
        mvc.perform(get(PATH).principal(ACTOR::toString)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("UPSTREAM_UNAVAILABLE"));
        verifyNoInteractions(children);

        doReturn(Optional.of(confirmed())).when(finance).latestConfirmed(ACTOR, FAMILY);
        when(children.findRegisteredByFamilyId(FAMILY)).thenThrow(new DataAccessResourceFailureException("test failure"));
        mvc.perform(get(PATH).principal(ACTOR::toString)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("UPSTREAM_UNAVAILABLE"));
    }

    @Test
    void hidesResultsIfChildReadPermissionIsRevokedDuringQuery() throws Exception {
        allowConfirmed();
        when(access.allowed(ACTOR, FAMILY)).thenReturn(true, false);
        when(children.findRegisteredByFamilyId(FAMILY))
                .thenReturn(List.of(new ChildSummary(UUID.randomUUID(), "시연 자녀", LocalDate.of(2020, 5, 10))));
        mvc.perform(get(PATH).principal(ACTOR::toString)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    private void allowConfirmed() {
        when(finance.latestConfirmed(ACTOR, FAMILY)).thenReturn(Optional.of(confirmed()));
    }

    private static ConfirmedAnalysis confirmed() {
        return new ConfirmedAnalysis(UUID.randomUUID(), FAMILY, "CONFIRMED", Availability.LIMITED,
                List.of(YearMonth.of(2026, 1), YearMonth.of(2026, 2)), new ScopeSummary(1, false),
                100_000L, 110_000L, -10_000L, Instant.parse("2026-04-01T00:00:00Z"), null);
    }
}
