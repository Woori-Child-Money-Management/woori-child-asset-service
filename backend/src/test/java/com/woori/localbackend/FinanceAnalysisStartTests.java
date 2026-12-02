package com.woori.localbackend;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.woori.childasset.householdfinance.analysis.FinanceAnalysisController;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AccessSnapshot;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AnalysisFailure;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.FailureCode;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Grant;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Sector;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Availability;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Quality;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Reason;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Resource;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Result;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.State;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class FinanceAnalysisStartTests {
    private static final UUID ACTOR = UUID.randomUUID();
    private static final UUID FAMILY = UUID.randomUUID();
    private static final UUID KEY = UUID.randomUUID();
    private static final YearMonth JAN = YearMonth.of(2026, 1);
    private static final YearMonth MAR = JAN.plusMonths(2);
    private static final String PATH = "/api/v1/families/" + FAMILY + "/finance-analyses";
    private final FinanceCollectionService collection = mock(FinanceCollectionService.class);
    private final AtomicReference<AccessSnapshot> access = new AtomicReference<>(
            new AccessSnapshot("v1", 2, false, Set.of("mock-subject"), Map.of()));
    private final AtomicReference<UUID> latest = new AtomicReference<>();
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        var service = new FinanceAnalysisService(collection, (actor, family) -> {
            if (access.get() == null) {
                throw new AnalysisFailure(FailureCode.FORBIDDEN);
            }
            return access.get();
        }, LocalBackendApplication.inMemoryDrafts(), (actor, family) -> Optional.ofNullable(latest.get()));
        mvc = MockMvcBuilders.standaloneSetup(new FinanceAnalysisController(service)).build();
    }

    @Test
    void createsRestrictedDraftAndReusesItForTheSameKeyWithCurrentAccess() throws Exception {
        when(collection.collect(ACTOR, FAMILY)).thenReturn(limited());
        String response = mvc.perform(request(KEY, "{}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.availabilityCode").value("LIMITED"))
                .andExpect(jsonPath("$.data.analysisMonths[1]").value("2026-03"))
                .andExpect(jsonPath("$.data.scopeSummary.partialScope").value(true))
                .andExpect(jsonPath("$.data.scopeSummary.participatingGuardianCount").value(1))
                .andExpect(jsonPath("$.data.collection").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        mvc.perform(request(KEY, "{}")).andExpect(status().isCreated())
                .andExpect(result -> org.assertj.core.api.Assertions.assertThat(result.getResponse().getContentAsString())
                        .isEqualTo(response));
        mvc.perform(request(KEY, "{\"unexpected\":true}")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        access.set(new AccessSnapshot("v2", 2, true, Set.of(), Map.of()));
        mvc.perform(request(KEY, "{}")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_CONTEXT"));
        access.set(null);
        mvc.perform(request(KEY, "{}")).andExpect(status().isForbidden());
        verify(collection).collect(ACTOR, FAMILY);
    }

    @Test
    void returnsUnavailableAndOnlyOffersACurrentlyAccessibleConfirmedResult() throws Exception {
        when(collection.collect(ACTOR, FAMILY)).thenReturn(
                result(Availability.UNAVAILABLE, Reason.NO_CONSENT, List.of(), List.of()));
        mvc.perform(request(KEY, "{}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reasonCode").value("NO_CONSENT"))
                .andExpect(jsonPath("$.data.nextAction").value("REQUEST_CONSENT"))
                .andExpect(jsonPath("$.data.analysisId").doesNotExist());
        var earlier = UUID.randomUUID();
        latest.set(earlier);
        mvc.perform(request(KEY, "{}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.latestAccessibleAnalysisId").value(earlier.toString()))
                .andExpect(jsonPath("$.data.nextAction").value("USE_LATEST_CONFIRMED"));
        latest.set(null);
        mvc.perform(request(KEY, "{}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.latestAccessibleAnalysisId").doesNotExist());
        verify(collection).collect(ACTOR, FAMILY);
    }

    @Test
    void rejectsMalformedInputBeforeCollection() throws Exception {
        mvc.perform(request(KEY, "{\"unexpected\":true}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"));
        mvc.perform(request(KEY, "[]")).andExpect(status().isBadRequest());
        mvc.perform(post(PATH).principal(ACTOR::toString).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(collection);
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request(UUID key,
                                                                                                    String body) {
        return post(PATH).principal(ACTOR::toString).header("Idempotency-Key", key.toString())
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static Result limited() {
        var scope = new Grant("mock-subject", "bank", Sector.BANK, Set.of("account"));
        var quality = new Quality(scope, Resource.BANK_TRANSACTIONS, "account", null, JAN, State.EMPTY, 0, true, null);
        return result(Availability.LIMITED, null, List.of(JAN, MAR), List.of(quality));
    }

    private static Result result(Availability availability, Reason reason, List<YearMonth> common, List<Quality> quality) {
        return new Result(UUID.randomUUID(), FAMILY, LocalDate.parse("2026-01-01"), LocalDate.parse("2026-03-31"),
                quality, List.of(), List.of(), common, availability, reason);
    }
}
