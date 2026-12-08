package com.woori.localbackend;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import com.woori.childasset.householdfinance.analysis.FinanceAnalysisController;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.Access;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AccessSnapshot;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AnalysisFailure;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.FailureCode;
import com.woori.childasset.householdfinance.analysis.FinanceMonthlyQueryService;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Grant;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Sector;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Availability;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.BankSource;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.CardSource;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Quality;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Reason;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Resource;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.Result;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService.State;
import com.woori.childasset.householdfinance.collection.MockMyDataApi.BankAccount;
import com.woori.childasset.householdfinance.collection.MockMyDataApi.BankTransaction;
import com.woori.childasset.householdfinance.collection.MockMyDataApi.Card;
import com.woori.childasset.householdfinance.collection.MockMyDataApi.CardItem;
import com.woori.childasset.householdfinance.collection.MockMyDataApi.CardStatement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
    private static final Grant BANK_DETAIL = new Grant("mock-subject", "bank", Sector.BANK, Set.of("account", "second"));
    private static final Grant CARD_DETAIL = new Grant("mock-subject", "card", Sector.CARD, Set.of("card"));
    private final FinanceCollectionService collection = mock(FinanceCollectionService.class);
    private final AtomicReference<AccessSnapshot> access = new AtomicReference<>(
            new AccessSnapshot("v1", 2, false, Set.of("mock-subject"), Map.of()));
    private final AtomicReference<Set<Grant>> detailAccess = new AtomicReference<>(Set.of(BANK_DETAIL, CARD_DETAIL));
    private final AtomicReference<Set<Grant>> sharedAccess = new AtomicReference<>(Set.of(BANK_DETAIL, CARD_DETAIL));
    private final AtomicBoolean sharingUnavailable = new AtomicBoolean();
    private final AtomicBoolean mayRelease = new AtomicBoolean(true);
    private final AtomicBoolean mayConfirm = new AtomicBoolean(true);
    private final InMemoryConfirmations confirmedStore = spy(new InMemoryConfirmations());
    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-04-01T01:00:00Z"));
    private final JsonMapper json = JsonMapper.builder().build();
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        var clock = mock(Clock.class);
        when(clock.instant()).thenAnswer(ignored -> now.get());
        var permissions = new Access() {
            @Override
            public AccessSnapshot requireStart(UUID actor, UUID family) {
                return requireDraftRead(actor, family);
            }

            @Override
            public AccessSnapshot requireDraftRead(UUID actor, UUID family) {
                if (access.get() == null) {
                    throw new AnalysisFailure(FailureCode.FORBIDDEN);
                }
                return access.get();
            }

            @Override
            public Set<Grant> requireTransactionRead(UUID actor, UUID family) {
                requireDraftRead(actor, family);
                return detailAccess.get();
            }

            @Override
            public AccessSnapshot requireTransferRelease(UUID actor, UUID family) {
                if (!mayRelease.get()) {
                    throw new AnalysisFailure(FailureCode.FORBIDDEN);
                }
                return requireDraftRead(actor, family);
            }

            @Override
            public AccessSnapshot requireConfirm(UUID actor, UUID family) {
                if (!mayConfirm.get()) {
                    throw new AnalysisFailure(FailureCode.FORBIDDEN);
                }
                return requireDraftRead(actor, family);
            }

            @Override
            public Set<Grant> requireConfirmedRead(UUID actor, UUID family) {
                requireDraftRead(actor, family);
                if (sharingUnavailable.get()) {
                    throw new AnalysisFailure(FailureCode.UPSTREAM_UNAVAILABLE);
                }
                return sharedAccess.get();
            }
        };
        var service = new FinanceAnalysisService(collection::collect, permissions, LocalBackendApplication.inMemoryDrafts(clock),
                confirmedStore, clock);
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
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEqualTo(response));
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
        when(collection.collect(ACTOR, FAMILY)).thenReturn(limited());
        String earlier = confirmNewDraft();
        mvc.perform(request(KEY, "{}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.latestAccessibleAnalysisId").value(earlier))
                .andExpect(jsonPath("$.data.nextAction").value("USE_LATEST_CONFIRMED"));
        sharedAccess.set(Set.of());
        mvc.perform(request(KEY, "{}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.latestAccessibleAnalysisId").doesNotExist());
        verify(collection, times(2)).collect(ACTOR, FAMILY);
    }

    @Test
    void latestConfirmedSelectsNewestOnlyAfterFilteringCurrentSharingRights() throws Exception {
        mvc.perform(get(PATH + "/latest-confirmed").principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.availability").value("NO_ACCESSIBLE_CONFIRMED"))
                .andExpect(jsonPath("$.data.analysis").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.nextAction").value("START_ANALYSIS"));

        when(collection.collect(ACTOR, FAMILY)).thenReturn(limited());
        var earlier = confirmNewDraft();
        now.updateAndGet(instant -> instant.plusSeconds(1));
        when(collection.collect(ACTOR, FAMILY)).thenReturn(
                LocalTransferFixture.collect(FAMILY, Clock.fixed(now.get(), ZoneOffset.UTC)));
        var later = confirmNewDraft();
        sharedAccess.set(Set.of(BANK_DETAIL, LocalTransferFixture.LEFT, LocalTransferFixture.RIGHT));
        mvc.perform(get(PATH + "/latest-confirmed").principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.availability").value("AVAILABLE"))
                .andExpect(jsonPath("$.data.analysis.analysisId").value(later))
                .andExpect(jsonPath("$.data.analysis.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.data.nextAction").doesNotExist());

        sharedAccess.set(Set.of(BANK_DETAIL, LocalTransferFixture.LEFT));
        mvc.perform(get(PATH + "/latest-confirmed").principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.analysis.analysisId").value(earlier));
        mvc.perform(get(PATH + "/" + later).principal(ACTOR::toString)).andExpect(status().isNotFound());
        sharedAccess.set(Set.of());
        mvc.perform(get(PATH + "/latest-confirmed").principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.availability").value("NO_ACCESSIBLE_CONFIRMED"));
    }

    @Test
    void latestConfirmedDistinguishesAccessAndStorageFailuresFromEmptyResults() throws Exception {
        var latestRequest = get(PATH + "/latest-confirmed").principal(ACTOR::toString);
        sharingUnavailable.set(true);
        mvc.perform(latestRequest).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("UPSTREAM_UNAVAILABLE"));
        sharingUnavailable.set(false);
        doThrow(new DataAccessResourceFailureException("test failure"))
                .when(confirmedStore).newestMatching(eq(FAMILY), any());
        mvc.perform(latestRequest).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("UPSTREAM_UNAVAILABLE"));
        access.set(null);
        mvc.perform(latestRequest).andExpect(status().isForbidden());
    }

    private String confirmNewDraft() throws Exception {
        var response = mvc.perform(request(UUID.randomUUID(), "{}")).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        var id = json.readTree(response).get("data").get("analysisId").asString();
        mvc.perform(confirmRequest(id, UUID.randomUUID(),
                "{\"expectedDraftVersion\":1,\"decisions\":[],\"excludeRemainingReviewRequired\":true}"))
                .andExpect(status().isOk());
        return id;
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

    @Test
    void readsTheH01DraftWithoutRecollectingAndReappliesCurrentSharing() throws Exception {
        when(collection.collect(ACTOR, FAMILY)).thenReturn(limited());
        var created = createDraft();
        String path = PATH + "/" + created.get("analysisId").asString();

        String response = mvc.perform(get(path).principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.draftVersion").value(1))
                .andExpect(jsonPath("$.data.reviewGroups[0].label").value("시연 업체"))
                .andExpect(jsonPath("$.data.reviewGroups[0].totalKrw").value(200))
                .andExpect(jsonPath("$.data.collection").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(response).get("data")).isEqualTo(created);

        access.set(new AccessSnapshot("v1", 2, false, Set.of(), Map.of()));
        mvc.perform(get(path).principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reviewGroups[0].label").value("소득 항목"))
                .andExpect(jsonPath("$.data.reviewGroups[0].totalKrw").doesNotExist());
        verify(collection).collect(ACTOR, FAMILY);
    }

    @Test
    void checksFamilyAndCurrentScopeBeforeReturningADraft() throws Exception {
        when(collection.collect(ACTOR, FAMILY)).thenReturn(limited());
        String id = createDraft().get("analysisId").asString();
        String path = PATH + "/" + id;
        String otherFamily = "/api/v1/families/" + UUID.randomUUID() + "/finance-analyses/" + id;

        mvc.perform(get(otherFamily).principal(ACTOR::toString)).andExpect(status().isNotFound());
        mvc.perform(get(PATH + "/invalid").principal(ACTOR::toString)).andExpect(status().isBadRequest());
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        access.set(new AccessSnapshot("v2", 2, true, Set.of(), Map.of()));
        mvc.perform(get(path).principal(ACTOR::toString)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_CONTEXT"));
        access.set(null);
        mvc.perform(get(path).principal(ACTOR::toString)).andExpect(status().isForbidden());
    }

    @Test
    void expiredDraftRequiresStartingAgainWithANewIdempotencyKey() throws Exception {
        when(collection.collect(ACTOR, FAMILY)).thenReturn(limited());
        String id = createDraft().get("analysisId").asString();
        now.updateAndGet(instant -> instant.plus(Duration.ofMinutes(30)));
        mvc.perform(get(PATH + "/" + id).principal(ACTOR::toString)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.details.nextAction").value("RETRY_ANALYSIS"));
        mvc.perform(request(KEY, "{}")).andExpect(status().isNotFound());
        mvc.perform(request(UUID.randomUUID(), "{}")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.analysisId").value(org.hamcrest.Matchers.not(id)));
        verify(collection, times(2)).collect(ACTOR, FAMILY);
    }

    @Test
    void pagesOnlyTheSelectedGroupAndKeepsOpaqueItemIdsStable() throws Exception {
        when(collection.collect(ACTOR, FAMILY)).thenReturn(withDetails());
        var draft = createDraft();
        String bank = detailPath(draft, 0);
        String card = detailPath(draft, 1);

        String first = mvc.perform(get(bank).principal(ACTOR::toString).param("limit", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].sourceType").value("BANK"))
                .andExpect(jsonPath("$.data.items[0].label").value("시연 업체 급여"))
                .andExpect(jsonPath("$.data.items[0].amountKrw").value(200))
                .andExpect(jsonPath("$.data.items[0].sourceRowKey").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        var page = json.readTree(first).get("data");
        String cursor = page.get("nextCursor").asString();
        assertThat(cursor).isEqualTo(page.get("items").get(0).get("itemId").asString());

        mvc.perform(get(bank).principal(ACTOR::toString).param("limit", "1").param("cursor", cursor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].attributionMonth").value("2026-03"))
                .andExpect(jsonPath("$.data.items[0].amountKrw").value(450))
                .andExpect(jsonPath("$.data.nextCursor").value(org.hamcrest.Matchers.nullValue()));
        mvc.perform(get(bank).principal(ACTOR::toString).param("limit", "1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].itemId").value(cursor));
        mvc.perform(get(card).principal(ACTOR::toString).param("cursor", cursor)).andExpect(status().isBadRequest());
        mvc.perform(get(card).principal(ACTOR::toString))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].sourceType").value("CARD"))
                .andExpect(jsonPath("$.data.items[0].transactionDate").value("2025-12-28"))
                .andExpect(jsonPath("$.data.items[0].attributionMonth").value("2026-01"))
                .andExpect(jsonPath("$.data.items[0].amountKrw").value(100))
                .andExpect(jsonPath("$.data.items[0].reasonCodes[0]").value("CARD_INSTALLMENT"));
        verify(collection).collect(ACTOR, FAMILY);
    }

    @Test
    void previewIncludesSummarySharedAmountsWithoutExposingTransactionDetails() throws Exception {
        when(collection.collect(ACTOR, FAMILY)).thenReturn(withDetails());
        access.set(new AccessSnapshot("summary", 2, false, Set.of(), Map.of()));
        detailAccess.set(Set.of());
        var draft = createDraft();
        String path = PATH + "/" + draft.get("analysisId").asString();
        mvc.perform(get(path).principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.preview.autoIncomeTotalKrw").value(650))
                .andExpect(jsonPath("$.data.preview.autoFixedExpenseTotalKrw").value(100))
                .andExpect(jsonPath("$.data.preview.summaryOnly").value(true))
                .andExpect(jsonPath("$.data.reviewGroups[0].label").value("소득 항목"))
                .andExpect(jsonPath("$.data.reviewGroups[0].totalKrw").value(org.hamcrest.Matchers.nullValue()));
        mvc.perform(get(detailPath(draft, 0)).principal(ACTOR::toString)).andExpect(status().isForbidden());

        sharedAccess.set(Set.of());
        access.set(new AccessSnapshot("unshared", 2, false, Set.of(), Map.of()));
        mvc.perform(get(path).principal(ACTOR::toString)).andExpect(status().isConflict());
        mvc.perform(request(UUID.randomUUID(), "{}")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.preview.autoIncomeTotalKrw").value(0))
                .andExpect(jsonPath("$.data.preview.autoFixedExpenseTotalKrw").value(0))
                .andExpect(jsonPath("$.data.preview.summaryOnly").value(false));
    }

    @Test
    void checksRawAccountAndCardAccessIndependentlyOfDraftSummary() throws Exception {
        when(collection.collect(ACTOR, FAMILY)).thenReturn(withDetails());
        var draft = createDraft();
        String bank = detailPath(draft, 0);
        String card = detailPath(draft, 1);
        detailAccess.set(Set.of(new Grant("mock-subject", "bank", Sector.BANK, Set.of("second"))));

        mvc.perform(get(bank).principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].amountKrw").value(450));
        mvc.perform(get(card).principal(ACTOR::toString)).andExpect(status().isForbidden());
        mvc.perform(get(PATH + "/" + draft.get("analysisId").asString()).principal(ACTOR::toString))
                .andExpect(status().isOk());

        detailAccess.set(Set.of());
        mvc.perform(get(bank).principal(ACTOR::toString)).andExpect(status().isForbidden());
        verify(collection).collect(ACTOR, FAMILY);
    }

    @Test
    void rejectsInvalidPageRequestsAndExpiredDrafts() throws Exception {
        when(collection.collect(ACTOR, FAMILY)).thenReturn(withDetails());
        var draft = createDraft();
        String bank = detailPath(draft, 0);
        for (String invalid : List.of("0", "101", "many")) {
            mvc.perform(get(bank).principal(ACTOR::toString).param("limit", invalid))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(get(bank).principal(ACTOR::toString).param("cursor", "not-a-uuid"))
                .andExpect(status().isBadRequest());
        String missing = PATH + "/" + draft.get("analysisId").asString()
                + "/review-groups/" + UUID.randomUUID() + "/transactions";
        mvc.perform(get(missing).principal(ACTOR::toString)).andExpect(status().isNotFound());
        now.updateAndGet(instant -> instant.plus(Duration.ofMinutes(30)));
        mvc.perform(get(bank).principal(ACTOR::toString)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.details.nextAction").value("RETRY_ANALYSIS"));
    }

    @Test
    void releasesBothTransfersForReviewAndKeepsOtherUnreleasedTransferId() throws Exception {
        var draft = startTransferDraft();
        String id = draft.get("analysisId").asString();
        var ids = transferIds(draft);
        assertThat(ids).hasSize(2);
        String first = releasePath(id, ids.getFirst());
        String remaining = releasePath(id, ids.getLast());

        var revised = release(first, 1, 200).get("data");
        assertThat(revised.get("analysisId").asString()).isEqualTo(id);
        assertThat(revised.get("draftVersion").asInt()).isEqualTo(2);
        assertThat(revised.get("warnings").valueStream().map(JsonNode::asString)).contains("REVIEW_SELECTIONS_RESET");
        assertThat(transferIds(revised)).containsExactly(ids.getLast());
        var restored = revised.get("reviewGroups").valueStream()
                .filter(group -> "INTERNAL_TRANSFER_RELEASED".equals(group.get("reasonCodes").get(0).asString()))
                .toList();
        assertThat(restored).hasSize(2).allSatisfy(group -> {
            assertThat(group.get("classification").asString()).isEqualTo("REVIEW_REQUIRED");
            assertThat(group.get("decisionMode").asString()).isEqualTo("INCLUDE_OR_EXCLUDE");
        });
        assertThat(restored).extracting(group -> group.get("category").asString())
                .containsExactlyInAnyOrder("INCOME", "FIXED_EXPENSE");

        mvc.perform(get(PATH + "/" + id).principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.draftVersion").value(2));
        mvc.perform(request(KEY, "{}")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.draftVersion").value(2));
        assertThat(release(remaining, 1, 409).get("code").asString()).isEqualTo("REVISION_CONFLICT");
        release(first, 2, 404);
        var finalDraft = release(remaining, 2, 200).get("data");
        assertThat(finalDraft.get("draftVersion").asInt()).isEqualTo(3);
        assertThat(transferIds(finalDraft)).isEmpty();
        assertThat(finalDraft.get("reviewGroups").valueStream().mapToInt(group -> group.get("itemCount").asInt()).sum())
                .isEqualTo(4);
        verify(collection).collect(ACTOR, FAMILY);
    }

    @Test
    void requiresEditPermissionAndRawAccessToBothTransactions() throws Exception {
        var draft = startTransferDraft();
        String id = draft.get("analysisId").asString();
        String path = releasePath(id, transferIds(draft).getFirst());
        mayRelease.set(false);
        release(path, 1, 403);
        mayRelease.set(true);
        detailAccess.set(Set.of(LocalTransferFixture.LEFT));
        release(path, 1, 403);
        detailAccess.set(LocalTransferFixture.GRANTS);
        release(path, 0, 400);
        mvc.perform(get(PATH + "/" + id).principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.draftVersion").value(1));
        release(path, 1, 200);
    }

    @Test
    void concurrentReleasesWithTheSameVersionCommitOnlyOneChange() throws Exception {
        var draft = startTransferDraft();
        String id = draft.get("analysisId").asString();
        var ids = transferIds(draft);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(() -> releaseResponse(releasePath(id, ids.getFirst()), 1).getStatus());
            var second = executor.submit(() -> releaseResponse(releasePath(id, ids.getLast()), 1).getStatus());
            assertThat(List.of(first.get(), second.get())).containsExactlyInAnyOrder(200, 409);
        }
        mvc.perform(get(PATH + "/" + id).principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.draftVersion").value(2));
    }

    @Test
    void confirmsActualSelectionsAndReadsTheSameResultAfterDraftExpiry() throws Exception {
        var draft = startTransferDraft();
        String id = draft.get("analysisId").asString();
        var revised = release(releasePath(id, transferIds(draft).getFirst()), 1, 200).get("data");
        var income = revised.get("reviewGroups").valueStream()
                .filter(group -> "INCOME".equals(group.get("category").asString())
                        && "REVIEW_REQUIRED".equals(group.get("classification").asString())).findFirst().orElseThrow();
        long expected = (income.get("totalKrw").asLong() + 1) / 3;
        String body = "{\"expectedDraftVersion\":2,\"decisions\":[{\"groupId\":\""
                + income.get("groupId").asString() + "\",\"action\":\"INCLUDE\"}],\"excludeRemainingReviewRequired\":true}";
        UUID key = UUID.randomUUID();
        String saved = mvc.perform(confirmRequest(id, key, body)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.data.monthlyAvgIncomeKrw").value(expected))
                .andExpect(jsonPath("$.data.monthlyAvgFixedExpenseKrw").value(0))
                .andExpect(jsonPath("$.data.monthlyAvailableKrw").value(expected))
                .andExpect(jsonPath("$.data.comparison").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        var stored = confirmedStore.find(FAMILY, UUID.fromString(id)).orElseThrow();
        assertThat(stored.initialBaseline()).isTrue();
        assertThat(stored.decisions()).hasSize(4);
        assertThat(stored.decisions().stream().filter(decision -> decision.included()).count()).isEqualTo(1);
        mvc.perform(get(PATH + "/" + id).principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CONFIRMED"));
        release(releasePath(id, transferIds(revised).getFirst()), 2, 409);
        mvc.perform(confirmRequest(id, UUID.randomUUID(), body)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REVISION_CONFLICT"));
        mvc.perform(confirmRequest(id, key, body.replace("true", "false"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));

        now.updateAndGet(instant -> instant.plus(Duration.ofMinutes(30)));
        mvc.perform(confirmRequest(id, key, body)).andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEqualTo(saved));
        mayConfirm.set(false);
        mvc.perform(confirmRequest(id, key, body)).andExpect(status().isForbidden());
    }

    @Test
    void blocksUnreviewedTransactionsLockedChoicesAndStaleVersionsWithoutSaving() throws Exception {
        var draft = startTransferDraft();
        String id = draft.get("analysisId").asString();
        var revised = release(releasePath(id, transferIds(draft).getFirst()), 1, 200).get("data");
        String empty = "{\"expectedDraftVersion\":2,\"decisions\":[]}";
        UUID key = UUID.randomUUID();
        mvc.perform(confirmRequest(id, key, empty)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("REVIEW_INCOMPLETE"));
        mvc.perform(confirmRequest(id, key, empty.replace(":2", ":1"))).andExpect(status().isConflict());
        var locked = revised.get("reviewGroups").valueStream()
                .filter(group -> "RELEASE_TRANSFER".equals(group.get("decisionMode").asString())).findFirst().orElseThrow();
        var invalid = "{\"expectedDraftVersion\":2,\"decisions\":[{\"groupId\":\""
                + locked.get("groupId").asString() + "\",\"action\":\"INCLUDE\"}]}";
        mvc.perform(confirmRequest(id, key, invalid)).andExpect(status().isBadRequest());
        assertThat(confirmedStore.find(FAMILY, UUID.fromString(id))).isEmpty();
        mvc.perform(get(PATH + "/" + id).principal(ACTOR::toString)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"));
    }

    @Test
    void concurrentConfirmationsCreateOnlyOneFamilyBaseline() throws Exception {
        detailAccess.set(LocalTransferFixture.GRANTS);
        when(collection.collect(ACTOR, FAMILY)).thenAnswer(ignored ->
                LocalTransferFixture.collect(FAMILY, Clock.fixed(now.get(), ZoneOffset.UTC)));
        var first = createDraft();
        var secondResponse = mvc.perform(request(UUID.randomUUID(), "{}")).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String firstId = first.get("analysisId").asString();
        String secondId = json.readTree(secondResponse).get("data").get("analysisId").asString();
        String body = "{\"expectedDraftVersion\":1,\"decisions\":[]}";
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var a = executor.submit(() -> mvc.perform(confirmRequest(firstId, UUID.randomUUID(), body))
                    .andReturn().getResponse().getStatus());
            var b = executor.submit(() -> mvc.perform(confirmRequest(secondId, UUID.randomUUID(), body))
                    .andReturn().getResponse().getStatus());
            assertThat(List.of(a.get(), b.get())).containsExactly(200, 200);
        }
        assertThat(List.of(confirmedStore.find(FAMILY, UUID.fromString(firstId)).orElseThrow().initialBaseline(),
                confirmedStore.find(FAMILY, UUID.fromString(secondId)).orElseThrow().initialBaseline()))
                .containsExactlyInAnyOrder(true, false);
    }

    @Test
    void publishesCommittedMonthsAndCorrectsTheMonthWithoutReplacingTheInitialBaseline() throws Exception {
        var businessClock = Clock.fixed(now.get(), ZoneOffset.UTC);
        var monthly = new FinanceMonthlyQueryService(confirmedStore, (family, scope) -> true, businessClock);
        var from = JAN.minusMonths(1);
        var to = MAR.plusMonths(1);
        var draft = startTransferDraft();
        String originalId = draft.get("analysisId").asString();
        var before = monthly.read(FAMILY, null, from, to);
        assertThat(before.baseline()).isNull();
        assertThat(before.months()).extracting(FinanceMonthlyQueryService.MonthValue::status).containsExactly(
                FinanceMonthlyQueryService.Status.MISSING, FinanceMonthlyQueryService.Status.MISSING,
                FinanceMonthlyQueryService.Status.MISSING, FinanceMonthlyQueryService.Status.MISSING,
                FinanceMonthlyQueryService.Status.UNCONFIRMED);

        confirmReleasedIncome(draft, 80_000);
        var first = monthly.read(FAMILY, null, from, to);
        assertThat(first.baseline().analysisId()).hasToString(originalId);
        assertThat(first.baseline().referenceMonth()).isEqualTo(MAR);
        assertThat(first.baseline().availableKrw()).isEqualTo(26_667);
        assertThat(first.scopeKey()).matches("[0-9a-f]{64}");
        assertThat(first.months()).extracting(FinanceMonthlyQueryService.MonthValue::availableKrw)
                .containsExactly(null, 0L, 0L, 80_000L, null);

        now.updateAndGet(instant -> instant.plusSeconds(1));
        var created = mvc.perform(request(UUID.randomUUID(), "{}")).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        var correction = json.readTree(created).get("data");
        confirmReleasedIncome(correction, 90_000);
        var updated = monthly.read(FAMILY, first.scopeKey(), MAR, MAR);
        assertThat(updated.baseline()).isEqualTo(first.baseline());
        assertThat(updated.months()).singleElement().satisfies(row -> {
            assertThat(row.month()).isEqualTo(MAR);
            assertThat(row.availableKrw()).isEqualTo(90_000L);
            assertThat(row.calculationVersion()).isEqualTo(first.baseline().calculationVersion());
            assertThat(row.confirmedAt()).isAfter(first.months().get(3).confirmedAt());
        });

        String otherScope = "f".repeat(64);
        assertThat(monthly.read(FAMILY, otherScope, MAR, MAR).months())
                .singleElement().satisfies(row -> assertThat(row.status()).isEqualTo(FinanceMonthlyQueryService.Status.MISSING));
        var revoked = new FinanceMonthlyQueryService(confirmedStore, (family, scope) -> otherScope.equals(scope), businessClock);
        assertThat(revoked.read(FAMILY, otherScope, MAR, MAR).baseline()).isNull();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> revoked.read(FAMILY, first.scopeKey(), MAR, MAR))
                .isInstanceOfSatisfying(AnalysisFailure.class, failure -> assertThat(failure.code()).isEqualTo(FailureCode.FORBIDDEN));
    }

    private void confirmReleasedIncome(JsonNode draft, int amount) throws Exception {
        String id = draft.get("analysisId").asString();
        String transfer = draft.get("reviewGroups").valueStream()
                .filter(group -> group.get("totalKrw").asInt() == amount)
                .map(group -> group.get("transferId").asString()).findFirst().orElseThrow();
        var revised = release(releasePath(id, transfer), 1, 200).get("data");
        String groupId = revised.get("reviewGroups").valueStream()
                .filter(group -> "INCOME".equals(group.get("category").asString())
                        && "INTERNAL_TRANSFER_RELEASED".equals(group.get("reasonCodes").get(0).asString()))
                .map(group -> group.get("groupId").asString()).findFirst().orElseThrow();
        String body = "{\"expectedDraftVersion\":2,\"decisions\":[{\"groupId\":\"" + groupId
                + "\",\"action\":\"INCLUDE\"}],\"excludeRemainingReviewRequired\":true}";
        mvc.perform(confirmRequest(id, UUID.randomUUID(), body)).andExpect(status().isOk());
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder confirmRequest(
            String id, UUID key, String body) {
        return post(PATH + "/" + id + "/confirm").principal(ACTOR::toString)
                .header("Idempotency-Key", key.toString()).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private JsonNode startTransferDraft() throws Exception {
        access.set(new AccessSnapshot("v1", 2, false,
                Set.of(LocalTransferFixture.LEFT.subjectKey(), LocalTransferFixture.RIGHT.subjectKey()), Map.of()));
        detailAccess.set(LocalTransferFixture.GRANTS);
        sharedAccess.set(LocalTransferFixture.GRANTS);
        when(collection.collect(ACTOR, FAMILY)).thenReturn(
                LocalTransferFixture.collect(FAMILY, Clock.fixed(now.get(), ZoneOffset.UTC)));
        return createDraft();
    }

    private JsonNode release(String path, int version, int expectedStatus) throws Exception {
        var response = releaseResponse(path, version);
        assertThat(response.getStatus()).isEqualTo(expectedStatus);
        return json.readTree(response.getContentAsString());
    }

    private org.springframework.mock.web.MockHttpServletResponse releaseResponse(String path, int version) throws Exception {
        return mvc.perform(post(path).principal(ACTOR::toString).contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedDraftVersion\":" + version + "}")).andReturn().getResponse();
    }

    private static String releasePath(String draftId, String transferId) {
        return PATH + "/" + draftId + "/internal-transfers/" + transferId + "/release";
    }

    private static List<String> transferIds(JsonNode draft) {
        return draft.get("reviewGroups").valueStream().map(group -> group.get("transferId"))
                .filter(value -> value != null && !value.isNull()).map(JsonNode::asString).distinct().toList();
    }

    private static String detailPath(JsonNode draft, int groupIndex) {
        return PATH + "/" + draft.get("analysisId").asString()
                + "/review-groups/" + draft.get("reviewGroups").get(groupIndex).get("groupId").asString()
                + "/transactions";
    }

    private JsonNode createDraft() throws Exception {
        String response = mvc.perform(request(KEY, "{}")).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("data");
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request(UUID key,
                                                                                                    String body) {
        return post(PATH).principal(ACTOR::toString).header("Idempotency-Key", key.toString())
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static Result limited() {
        var scope = new Grant("mock-subject", "bank", Sector.BANK, Set.of("account"));
        var quality = new Quality(scope, Resource.BANK_TRANSACTIONS, "account", null, JAN, State.COMPLETE, 1, true, null);
        var transaction = new BankTransaction("row", null, JAN.atDay(2), null, "IN", "TRANSFER", null, "KRW",
                200L, null, "시연 업체 급여", null, null, null);
        var source = new BankSource(scope, new BankAccount("account", "KRW"), transaction);
        return new Result(UUID.randomUUID(), FAMILY, JAN.atDay(1), MAR.atEndOfMonth(), List.of(quality),
                List.of(source), List.of(), List.of(JAN, MAR), Availability.LIMITED, null);
    }

    private static Result withDetails() {
        var original = limited();
        var secondTransaction = new BankTransaction("row-2", null, MAR.atDay(3), null, "IN", "TRANSFER", null,
                "KRW", 450L, null, "시연 업체 급여", null, null, null);
        var second = new BankSource(BANK_DETAIL, new BankAccount("second", "KRW"), secondTransaction);
        var card = new CardSource(CARD_DETAIL, new Card("card"), new CardStatement("statement", JAN, 100L, null, null),
                List.of(new CardItem("card-item", null, null, "시연 가맹점", LocalDate.of(2025, 12, 28), "KRW",
                        300L, 100L, 1, 3, null, null)));
        return new Result(original.runId(), original.familyId(), original.from(), original.to(), original.quality(),
                List.of(original.bank().getFirst(), second), List.of(card), original.commonMonths(), Availability.LIMITED, null);
    }

    private static Result result(Availability availability, Reason reason, List<YearMonth> common, List<Quality> quality) {
        return new Result(UUID.randomUUID(), FAMILY, LocalDate.parse("2026-01-01"), LocalDate.parse("2026-03-31"),
                quality, List.of(), List.of(), common, availability, reason);
    }
}
