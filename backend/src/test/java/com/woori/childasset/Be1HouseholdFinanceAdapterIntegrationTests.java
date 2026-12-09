package com.woori.childasset;

import static com.woori.childasset.Be1TestSupport.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import com.jayway.jsonpath.JsonPath;
import com.woori.childasset.consent.api.FinanceAccessApi;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AnalysisFailure;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.FailureCode;
import com.woori.childasset.householdfinance.collection.CollectionAccess;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Grant;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Sector;
import com.woori.childasset.householdfinance.dashboard.DashboardQueryService;
import com.woori.childasset.householdfinance.goal.ChildService;
import com.woori.childasset.householdfinance.goal.InitialPlanService;
import com.woori.childasset.householdfinance.goal.InitialPlanService.Action;

/** Contract tests of the BE1 adapters for BE2's access ports. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Tag("integration")
class Be1HouseholdFinanceAdapterIntegrationTests {
    private static final String BANK = """
            {"institutionCode":"MOCK_BANK","sector":"BANK","dataTypes":["BANK_TRANSACTION"]}""";
    private static final String CARD = """
            {"institutionCode":"MOCK_CARD","sector":"CARD","dataTypes":["CARD_STATEMENT"]}""";
    private static final Grant A_BANK = new Grant("subject-a", "MOCK_BANK", Sector.BANK, Set.of("DEMO-BANK-0"));
    private static final Grant A_CARD = new Grant("subject-a", "MOCK_CARD", Sector.CARD, Set.of("DEMO-CARD"));
    private static final Grant B_BANK = new Grant("subject-b", "MOCK_BANK", Sector.BANK, Set.of("DEMO-BANK-1"));

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private FinanceAnalysisService.Access analysisAccess;

    @Autowired
    private CollectionAccess collectionAccess;

    @Autowired
    private ChildService.ChildReadAccess childAccess;

    @Autowired
    private DashboardQueryService.Access dashboardAccess;

    @Autowired
    private InitialPlanService.Access planAccess;

    @Autowired
    private FinanceAccessApi finance;

    @Autowired
    private TransactionTemplate transactions;

    private Be1TestSupport support;
    private UUID a;
    private UUID b;
    private UUID outsider;
    private UUID familyId;

    @BeforeEach
    void setUp() throws Exception {
        support = new Be1TestSupport(jdbc);
        a = support.guardian("보호자A");
        b = support.guardian("보호자B");
        outsider = support.guardian("외부인");
        support.connection(a, "MOCK_BANK", "BANK", "subject-a", "DEMO-BANK-0");
        support.connection(a, "MOCK_CARD", "CARD", "subject-a", "DEMO-CARD");
        support.connection(b, "MOCK_BANK", "BANK", "subject-b", "DEMO-BANK-1");
        String created = mvc.perform(post("/api/v1/families").with(as(a))).andReturn().getResponse().getContentAsString();
        familyId = UUID.fromString(JsonPath.read(created, "$.data.familyId"));
        String invited = mvc.perform(post("/api/v1/families/{id}/invitations", familyId).with(as(a))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inviteeEmail\":\"" + Be1TestSupport.email(b) + "\"}"))
                .andReturn().getResponse().getContentAsString();
        mvc.perform(post("/api/v1/family-invitations/accept").with(as(b)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + JsonPath.read(invited, "$.data.inviteToken") + "\"}"))
                .andExpect(status().isOk());
    }

    @AfterEach
    void tearDown() {
        support.cleanup();
    }

    @Test
    void missingConsentsBlockCollectionAndStartButLeaveAnEmptyReadSnapshot() {
        assertThatThrownBy(() -> collectionAccess.authorizedGrants(a, familyId,
                LocalDate.of(2026, 9, 1), LocalDate.of(2026, 11, 30)))
                .isInstanceOfSatisfying(AnalysisFailure.class,
                        e -> assertThat(e.code()).isEqualTo(FailureCode.CONSENTS_PENDING));
        assertThatThrownBy(() -> analysisAccess.requireStart(a, familyId))
                .isInstanceOfSatisfying(AnalysisFailure.class,
                        e -> assertThat(e.code()).isEqualTo(FailureCode.CONSENTS_PENDING));
        var snapshot = analysisAccess.requireDraftRead(a, familyId);
        assertThat(snapshot.activeGuardianCount()).isEqualTo(2);
        assertThat(snapshot.restrictedCollectionScope()).isFalse();
        assertThat(snapshot.visibleLabelSubjects()).isEmpty();
    }

    @Test
    void oneReadyGuardianStillCannotStartWhileAnotherConsentIsPending() throws Exception {
        consent(a, mydata(BANK));
        consent(a, analysis());
        assertThatThrownBy(() -> analysisAccess.requireStart(a, familyId))
                .isInstanceOfSatisfying(AnalysisFailure.class,
                        e -> assertThat(e.code()).isEqualTo(FailureCode.CONSENTS_PENDING));
        assertThatThrownBy(() -> collectionAccess.authorizedGrants(a, familyId,
                LocalDate.of(2026, 9, 1), LocalDate.of(2026, 11, 30)))
                .isInstanceOfSatisfying(AnalysisFailure.class,
                        e -> assertThat(e.code()).isEqualTo(FailureCode.CONSENTS_PENDING));
    }

    @Test
    void grantsSnapshotsAndShareLevelsFollowConsents() throws Exception {
        consent(a, mydata(BANK + "," + CARD));
        consent(a, analysis());
        consent(a, share("SUMMARY", b));
        consent(b, mydata(BANK));
        consent(b, analysis());
        consent(b, share("DETAIL", a));

        assertThat(collectionAccess.authorizedGrants(a, familyId, LocalDate.of(2026, 9, 1), LocalDate.of(2026, 11, 30)))
                .containsExactlyInAnyOrder(A_BANK, A_CARD, B_BANK);

        var asA = analysisAccess.requireStart(a, familyId);
        assertThat(asA.version()).isEqualTo(finance.getFinanceAccess(a, familyId).accessVersion());
        assertThat(asA.restrictedCollectionScope()).isFalse();
        assertThat(asA.visibleLabelSubjects()).containsExactlyInAnyOrder("subject-a", "subject-b");
        assertThat(asA.guardianNames()).containsEntry("subject-a", "보호자A").containsEntry("subject-b", "보호자B");
        assertThat(analysisAccess.requireDraftRead(a, familyId)).isEqualTo(asA);

        // A shares only a summary with B: B sees A's sources in confirmed results but not raw details.
        assertThatThrownBy(() -> analysisAccess.requireStart(b, familyId))
                .isInstanceOfSatisfying(AnalysisFailure.class,
                        e -> assertThat(e.code()).isEqualTo(FailureCode.FORBIDDEN));
        assertThatThrownBy(() -> collectionAccess.authorizedGrants(b, familyId,
                LocalDate.of(2026, 9, 1), LocalDate.of(2026, 11, 30)))
                .isInstanceOfSatisfying(AnalysisFailure.class,
                        e -> assertThat(e.code()).isEqualTo(FailureCode.FORBIDDEN));
        var asB = analysisAccess.requireDraftRead(b, familyId);
        assertThat(asB.version()).isEqualTo(asA.version());
        assertThat(asB.visibleLabelSubjects()).containsExactly("subject-b");
        assertThat(analysisAccess.requireTransactionRead(b, familyId)).containsExactly(B_BANK);
        assertThat(analysisAccess.requireConfirmedRead(b, familyId)).containsExactlyInAnyOrder(A_BANK, A_CARD, B_BANK);
        assertThat(analysisAccess.requireTransactionRead(a, familyId)).containsExactlyInAnyOrder(A_BANK, A_CARD, B_BANK);

        // Narrowing A's consent to the bank leaves A's card connection out: partial scope.
        consent(a, mydata(BANK));
        var narrowed = analysisAccess.requireStart(a, familyId);
        assertThat(narrowed.restrictedCollectionScope()).isTrue();
        assertThat(narrowed.version()).isNotEqualTo(asA.version());
    }

    @Test
    void withoutShareTheOtherGuardiansSourcesAreNotReadable() throws Exception {
        consent(a, mydata(BANK));
        consent(a, analysis());
        consent(b, mydata(BANK));
        consent(b, analysis());
        assertThat(analysisAccess.requireConfirmedRead(b, familyId)).containsExactly(B_BANK);
        assertThat(analysisAccess.requireTransactionRead(b, familyId)).containsExactly(B_BANK);
    }

    @Test
    void confirmInsideTransactionUsesTheLockingRead() throws Exception {
        consent(a, mydata(BANK));
        consent(a, analysis());
        FinanceAnalysisService.AccessSnapshot snapshot =
                transactions.execute(tx -> analysisAccess.requireConfirm(a, familyId));
        assertThat(snapshot.version()).isEqualTo(analysisAccess.requireConfirm(a, familyId).version());
    }

    @Test
    void outsidersAndStorageRulesMapToBe2Failures() {
        assertThatThrownBy(() -> analysisAccess.requireStart(outsider, familyId))
                .isInstanceOfSatisfying(AnalysisFailure.class, e -> assertThat(e.code()).isEqualTo(FailureCode.FORBIDDEN));
        assertThatThrownBy(() -> collectionAccess.authorizedGrants(outsider, familyId, LocalDate.now(), LocalDate.now()))
                .isInstanceOf(AnalysisFailure.class);
        assertThat(childAccess.allowed(outsider, familyId)).isFalse();
        assertThat(dashboardAccess.canRead(outsider, familyId)).isFalse();
        assertThat(planAccess.find(outsider, familyId, Action.READ)).isNull();
        assertThat(childAccess.allowed(b, familyId)).isTrue();
        assertThat(dashboardAccess.canRead(b, familyId)).isTrue();
    }

    @Test
    void initialPlanRosterAndLeaderOnlyActions() {
        var roster = planAccess.find(a, familyId, Action.EDIT);
        assertThat(roster.leader()).isEqualTo(a);
        assertThat(roster.guardians()).containsExactlyInAnyOrder(a, b);
        assertThat(planAccess.find(b, familyId, Action.EDIT)).isNull();
        assertThat(planAccess.find(b, familyId, Action.DELETE)).isNull();
        assertThat(planAccess.find(b, familyId, Action.READ)).isEqualTo(roster);
        InitialPlanService.FamilyAccess confirmRoster =
                transactions.execute(tx -> planAccess.find(a, familyId, Action.CONFIRM));
        assertThat(confirmRoster).isEqualTo(roster);
        InitialPlanService.FamilyAccess invitedConfirmation =
                transactions.execute(tx -> planAccess.find(b, familyId, Action.CONFIRM));
        assertThat(invitedConfirmation).isNull();
    }

    private void consent(UUID actor, String body) throws Exception {
        int code = mvc.perform(post("/api/v1/families/{id}/finance-consents", familyId).with(as(actor))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse().getStatus();
        assertThat(code).isIn(200, 201);
    }

    private static String mydata(String sources) {
        return "{\"consentType\":\"MYDATA_CONNECTION\",\"policyVersion\":\"mydata-2026.12\",\"scope\":{\"sources\":["
                + sources + "]}}";
    }

    private static String analysis() {
        return "{\"consentType\":\"ANALYSIS\",\"policyVersion\":\"analysis-2026.12\",\"scope\":{}}";
    }

    private static String share(String level, UUID recipient) {
        return "{\"consentType\":\"FAMILY_SHARE\",\"policyVersion\":\"share-2026.12\",\"scope\":{\"level\":\"" + level
                + "\",\"recipientGuardianId\":\"" + recipient + "\"}}";
    }
}
