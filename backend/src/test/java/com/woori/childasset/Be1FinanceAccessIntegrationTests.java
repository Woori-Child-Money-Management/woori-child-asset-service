package com.woori.childasset;

import static com.woori.childasset.Be1TestSupport.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import com.jayway.jsonpath.JsonPath;
import com.woori.childasset.consent.api.AllowedSource;
import com.woori.childasset.consent.api.DataType;
import com.woori.childasset.consent.api.FinanceAccess;
import com.woori.childasset.consent.api.FinanceAccessApi;
import com.woori.childasset.consent.api.GuardianAccess;
import com.woori.childasset.consent.api.ShareLevel;
import com.woori.childasset.family.api.FamilyRole;
import com.woori.childasset.global.error.BusinessException;
import com.woori.childasset.global.error.ErrorCode;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Tag("integration")
class Be1FinanceAccessIntegrationTests {
    private static final String BANK = """
            {"institutionCode":"MOCK_BANK","sector":"BANK","dataTypes":["BANK_TRANSACTION"]}""";
    private static final String CARD = """
            {"institutionCode":"MOCK_CARD","sector":"CARD","dataTypes":["CARD_STATEMENT"]}""";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private FinanceAccessApi access;

    @Autowired
    private TransactionTemplate transactions;

    private Be1TestSupport support;
    private UUID a;
    private UUID b;
    private UUID familyId;

    @BeforeEach
    void setUp() throws Exception {
        support = new Be1TestSupport(jdbc);
        a = support.guardian("보호자A");
        b = support.guardian("보호자B");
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
    void noConsentIsANormalResultAndOutsidersAreForbidden() {
        FinanceAccess result = access.getFinanceAccess(a, familyId);
        assertThat(result.actorRole()).isEqualTo(FamilyRole.OWNER);
        assertThat(result.guardians()).hasSize(2).allSatisfy(g -> {
            assertThat(g.collectable()).isFalse();
            assertThat(g.allowedSources()).isEmpty();
        });
        UUID outsider = support.guardian("외부인");
        assertThatThrownBy(() -> access.getFinanceAccess(outsider, familyId))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.FORBIDDEN));
    }

    @Test
    void allowedSourcesFollowConsentsConnectionsAndKeys() throws Exception {
        register(a, mydata(BANK + "," + CARD));
        // Collection consent alone is not enough.
        assertThat(guardian(access.getFinanceAccess(a, familyId), a).collectable()).isFalse();
        register(a, analysis());
        register(b, mydata(BANK));
        register(b, analysis());

        FinanceAccess result = access.getFinanceAccess(a, familyId);
        GuardianAccess ga = guardian(result, a);
        assertThat(ga.collectable()).isTrue();
        assertThat(ga.collectionConsent()).isNotNull();
        assertThat(ga.allowedSources()).hasSize(2);
        AllowedSource bank = ga.allowedSources().stream().filter(s -> s.institutionCode().equals("MOCK_BANK")).findFirst()
                .orElseThrow();
        assertThat(bank.subjectKey()).isEqualTo("subject-a");
        assertThat(bank.dataTypes()).containsExactly(DataType.BANK_TRANSACTION);
        assertThat(bank.accountKeys()).containsExactly("DEMO-BANK-0");
        assertThat(bank.cardKeys()).isEmpty();
        assertThat(bank.toString()).doesNotContain("subject-a");
        AllowedSource card = ga.allowedSources().stream().filter(s -> s.institutionCode().equals("MOCK_CARD")).findFirst()
                .orElseThrow();
        assertThat(card.cardKeys()).containsExactly("DEMO-CARD");

        GuardianAccess gb = guardian(result, b);
        assertThat(gb.allowedSources()).extracting(AllowedSource::institutionCode).containsExactly("MOCK_BANK");
        assertThat(gb.allowedSources().getFirst().accountKeys()).containsExactly("DEMO-BANK-1");
    }

    @Test
    void shareLevelIsEvaluatedPerViewer() throws Exception {
        register(a, share("SUMMARY", b));
        FinanceAccess asB = access.getFinanceAccess(b, familyId);
        assertThat(guardian(asB, a).shareLevelToActor()).isEqualTo(ShareLevel.SUMMARY);
        assertThat(guardian(asB, b).shareLevelToActor()).isEqualTo(ShareLevel.SELF);
        FinanceAccess asA = access.getFinanceAccess(a, familyId);
        assertThat(guardian(asA, b).shareLevelToActor()).isEqualTo(ShareLevel.NONE);
        assertThat(asA.accessVersion()).isEqualTo(asB.accessVersion());
    }

    @Test
    void accessVersionChangesOnlyWithPermissionState() throws Exception {
        String v0 = access.getFinanceAccess(a, familyId).accessVersion();
        String consentId = register(a, mydata(BANK));
        String v1 = access.getFinanceAccess(b, familyId).accessVersion();
        assertThat(v1).isNotEqualTo(v0);

        register(a, mydata(BANK)); // identical re-request: same row
        assertThat(access.getFinanceAccess(a, familyId).accessVersion()).isEqualTo(v1);

        jdbc.update("UPDATE finance_connections SET expires_at = UTC_TIMESTAMP(6) WHERE user_id = ? AND status = 'CONNECTED'",
                a.toString());
        String expired = access.getFinanceAccess(a, familyId).accessVersion();
        assertThat(expired).isNotEqualTo(v1);

        mvc.perform(post("/api/v1/families/{id}/finance-consents/{cid}/revoke", familyId, consentId).with(as(a)))
                .andExpect(status().isOk());
        assertThat(access.getFinanceAccess(a, familyId).accessVersion()).isNotEqualTo(v1);
    }

    @Test
    void forUpdateRequiresCallerTransaction() {
        assertThatThrownBy(() -> access.getFinanceAccessForUpdate(a, familyId))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void revocationWaitsForConfirmationHoldingTheFamilyLock() throws Exception {
        String consentId = register(a, mydata(BANK));
        register(a, analysis());
        var locked = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);

        CompletableFuture<String> confirmation = CompletableFuture.supplyAsync(() -> transactions.execute(status -> {
            FinanceAccess current = access.getFinanceAccessForUpdate(a, familyId);
            assertThat(guardian(current, a).collectable()).isTrue();
            locked.countDown();
            await(release);
            return current.accessVersion();
        }));
        assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

        CompletableFuture<Integer> revocation = CompletableFuture.supplyAsync(() -> {
            try {
                return revoke(consentId).andReturn().getResponse().getStatus();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        // The revocation is blocked by the confirmation's family lock.
        assertThatThrownBy(() -> revocation.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
        release.countDown();
        String confirmedVersion = confirmation.get(10, TimeUnit.SECONDS);
        assertThat(revocation.get(10, TimeUnit.SECONDS)).isEqualTo(200);

        // After the revocation commits, a later confirmation sees a new version and no collectable source.
        FinanceAccess after = transactions.execute(status -> access.getFinanceAccessForUpdate(a, familyId));
        assertThat(after.accessVersion()).isNotEqualTo(confirmedVersion);
        assertThat(guardian(after, a).collectable()).isFalse();
    }

    private static GuardianAccess guardian(FinanceAccess access, UUID id) {
        return access.guardian(id).orElseThrow();
    }

    private static void await(java.util.concurrent.CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private String register(UUID actor, String body) throws Exception {
        String response = mvc.perform(post("/api/v1/families/{id}/finance-consents", familyId).with(as(actor))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.consentId");
    }

    private ResultActions revoke(String consentId) throws Exception {
        return mvc.perform(post("/api/v1/families/{id}/finance-consents/{cid}/revoke", familyId, consentId).with(as(a)));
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
