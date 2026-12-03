package com.woori.childasset;

import static com.woori.childasset.Be1TestSupport.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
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
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Tag("integration")
class Be1ConsentIntegrationTests {
    private static final String BANK = """
            {"institutionCode":"MOCK_BANK","sector":"BANK","dataTypes":["BANK_TRANSACTION"]}""";
    private static final String CARD = """
            {"institutionCode":"MOCK_CARD","sector":"CARD","dataTypes":["CARD_STATEMENT"]}""";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private Be1TestSupport support;
    private UUID a;
    private UUID b;
    private UUID outsider;
    private String family;

    @BeforeEach
    void setUp() throws Exception {
        support = new Be1TestSupport(jdbc);
        a = support.guardian("보호자A");
        b = support.guardian("보호자B");
        outsider = support.guardian("외부인");
        support.connection(a, "MOCK_BANK", "BANK", "subject-a", "DEMO-BANK-0");
        support.connection(a, "MOCK_CARD", "CARD", "subject-a", "DEMO-CARD");
        support.connection(b, "MOCK_BANK", "BANK", "subject-b", "DEMO-BANK-1");

        String created = mvc.perform(post("/api/v1/families").with(as(a)))
                .andReturn().getResponse().getContentAsString();
        family = JsonPath.read(created, "$.data.familyId");
        String invited = mvc.perform(post("/api/v1/families/{id}/invitations", family).with(as(a))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inviteeEmail\":\"" + Be1TestSupport.email(b) + "\"}"))
                .andReturn().getResponse().getContentAsString();
        mvc.perform(post("/api/v1/family-invitations/accept").with(as(b))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + JsonPath.read(invited, "$.data.inviteToken") + "\"}"))
                .andExpect(status().isOk());
    }

    @AfterEach
    void tearDown() {
        support.cleanup();
    }

    @Test
    void connectionListHidesMockIdentifiers() throws Exception {
        mvc.perform(get("/api/v1/finance-connections/me").with(as(a)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.items[0].institutionCode").value("MOCK_BANK"))
                .andExpect(jsonPath("$.data.items[0].institutionName").value("모의은행"))
                .andExpect(jsonPath("$.data.items[0].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.data.items[0].dataTypes[0]").value("BANK_TRANSACTION"))
                .andExpect(jsonPath("$.data.items[0].subjectKey").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].resourceKeys").doesNotExist());
        mvc.perform(get("/api/v1/families/{id}/finance-consents/me", family).with(as(b)))
                .andExpect(jsonPath("$.data.items.length()").value(0));
    }

    @Test
    void collectionConsentConnectsSelectedSourcesAndIsIdempotent() throws Exception {
        String first = register(a, mydata(BANK + "," + CARD))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.scope.sources.length()").value(2))
                .andExpect(jsonPath("$.data.revokedAt").value(nullValue()))
                .andReturn().getResponse().getContentAsString();
        String firstId = JsonPath.read(first, "$.data.consentId");
        Instant expiresAt = Instant.parse(JsonPath.read(first, "$.data.expiresAt"));
        Instant grantedAt = Instant.parse(JsonPath.read(first, "$.data.grantedAt"));
        assertThat(Duration.between(grantedAt, expiresAt)).isEqualTo(Duration.ofDays(365));
        assertThat(connectionStatuses(a)).containsExactly("CONNECTED", "CONNECTED");

        // Same scope in another order: existing row, no new history.
        register(a, mydata(CARD + "," + BANK))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.consentId").value(firstId));

        // Narrowing the scope supersedes the old row and disconnects the card.
        String narrowed = register(a, mydata(BANK)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(narrowed, "$.data.consentId")).isNotEqualTo(firstId);
        assertThat(connectionStatuses(a)).containsExactly("CONNECTED", "DISCONNECTED");

        // Explicit renewal creates a new row even for the same scope.
        mvc.perform(post("/api/v1/families/{id}/finance-consents", family).with(as(a))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("MYDATA_CONNECTION", "mydata-2026.12", "{\"sources\":[" + BANK + "]}", ",\"renew\":true")))
                .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/families/{id}/finance-consents/me", family).with(as(a)))
                .andExpect(jsonPath("$.data.items.length()").value(3))
                .andExpect(jsonPath("$.data.items[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.items[1].status").value("REVOKED"))
                .andExpect(jsonPath("$.data.items[2].status").value("REVOKED"));
    }

    @Test
    void invalidRequestsChangeNothing() throws Exception {
        register(a, body("MYDATA_CONNECTION", "old-version", "{\"sources\":[" + BANK + "]}", ""))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("POLICY_VERSION_MISMATCH"));
        register(a, mydata("{\"institutionCode\":\"MOCK_BANK\",\"sector\":\"BANK\",\"dataTypes\":[\"BANK_TRANSACTION\"],"
                + "\"accountKeys\":[\"DEMO-BANK-0\"]}"))
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_SCOPE"));
        register(b, mydata(CARD)).andExpect(jsonPath("$.code").value("SOURCE_NOT_AVAILABLE"));
        register(a, mydata("{\"institutionCode\":\"MOCK_BANK\",\"sector\":\"BANK\",\"dataTypes\":[\"CARD_STATEMENT\"]}"))
                .andExpect(status().isBadRequest());
        register(a, body("ANALYSIS", "analysis-2026.12", "{\"x\":1}", "")).andExpect(status().isBadRequest());
        register(a, body("ANALYSIS", "analysis-2026.12", "{}", ",\"renew\":true")).andExpect(status().isBadRequest());
        register(a, body("UNKNOWN", "v", "{}", "")).andExpect(status().isBadRequest());
        register(outsider, body("ANALYSIS", "analysis-2026.12", "{}", ""))
                .andExpect(status().isForbidden());

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_consents WHERE family_id = ?", Integer.class, family))
                .isZero();
        assertThat(connectionStatuses(a)).containsExactly("AVAILABLE", "AVAILABLE");
    }

    @Test
    void shareConsentRequiresCurrentCoGuardian() throws Exception {
        register(a, share("SUMMARY", b)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.scope.level").value("SUMMARY"))
                .andExpect(jsonPath("$.data.scope.recipientGuardianId").value(b.toString()))
                .andExpect(jsonPath("$.data.expiresAt").value(nullValue()));
        register(a, share("DETAIL", a)).andExpect(status().isBadRequest());
        register(a, share("DETAIL", outsider)).andExpect(status().isBadRequest());
        register(a, body("ANALYSIS", "analysis-2026.12", "{}", "")).andExpect(status().isCreated());
    }

    @Test
    void revokeDisconnectsAndIsSafeToRepeat() throws Exception {
        String id = JsonPath.read(register(a, mydata(BANK + "," + CARD)).andReturn().getResponse().getContentAsString(),
                "$.data.consentId");

        revoke(b, id).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        revoke(outsider, id).andExpect(status().isForbidden());
        revoke(a, id).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REVOKED"))
                .andExpect(jsonPath("$.data.revokedAt").isNotEmpty());
        assertThat(connectionStatuses(a)).containsExactly("DISCONNECTED", "DISCONNECTED");
        revoke(a, id).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("REVOKED"));

        // Re-consent after revocation connects again.
        register(a, mydata(BANK)).andExpect(status().isCreated());
        assertThat(connectionStatuses(a)).containsExactly("CONNECTED", "DISCONNECTED");
    }

    @Test
    void expiredConsentIsReportedAndCanBeRegisteredAgain() throws Exception {
        String id = JsonPath.read(register(a, mydata(BANK)).andReturn().getResponse().getContentAsString(),
                "$.data.consentId");
        jdbc.update("UPDATE finance_consents SET expires_at = UTC_TIMESTAMP(6) WHERE id = ?", id);
        jdbc.update("UPDATE finance_connections SET expires_at = UTC_TIMESTAMP(6) WHERE user_id = ? AND status = 'CONNECTED'",
                a.toString());

        mvc.perform(get("/api/v1/families/{id}/finance-consents/me", family).with(as(a)))
                .andExpect(jsonPath("$.data.items[0].status").value("EXPIRED"));
        mvc.perform(get("/api/v1/finance-connections/me").with(as(a)))
                .andExpect(jsonPath("$.data.items[0].status").value("EXPIRED"));
        revoke(a, id).andExpect(jsonPath("$.data.status").value("EXPIRED"))
                .andExpect(jsonPath("$.data.revokedAt").value(nullValue()));

        String renewed = register(a, mydata(BANK)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(renewed, "$.data.consentId")).isNotEqualTo(id);
        mvc.perform(get("/api/v1/finance-connections/me").with(as(a)))
                .andExpect(jsonPath("$.data.items[0].status").value("CONNECTED"));
    }

    @Test
    void leavingRevokesOwnConsentsSharesToLeaverAndConnections() throws Exception {
        register(a, mydata(BANK)).andExpect(status().isCreated());
        register(a, share("DETAIL", b)).andExpect(status().isCreated());
        register(b, mydata(BANK)).andExpect(status().isCreated());
        register(b, body("ANALYSIS", "analysis-2026.12", "{}", "")).andExpect(status().isCreated());
        register(b, share("SUMMARY", a)).andExpect(status().isCreated());

        mvc.perform(delete("/api/v1/families/{id}/members/me", family).with(as(b))).andExpect(status().isNoContent());

        assertThat(activeTypes(b)).isEmpty();
        assertThat(activeTypes(a)).containsExactly("MYDATA_CONNECTION");
        assertThat(connectionStatuses(b)).containsExactly("DISCONNECTED");
        assertThat(connectionStatuses(a)).containsExactly("CONNECTED", "AVAILABLE");
        mvc.perform(get("/api/v1/families/{id}/finance-consents/me", family).with(as(b)))
                .andExpect(status().isForbidden());
    }

    private ResultActions register(UUID actor, String body) throws Exception {
        return mvc.perform(post("/api/v1/families/{id}/finance-consents", family).with(as(actor))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions revoke(UUID actor, String consentId) throws Exception {
        return mvc.perform(post("/api/v1/families/{id}/finance-consents/{cid}/revoke", family, consentId)
                .with(as(actor)));
    }

    private static String mydata(String sources) {
        return body("MYDATA_CONNECTION", "mydata-2026.12", "{\"sources\":[" + sources + "]}", "");
    }

    private static String share(String level, UUID recipient) {
        return body("FAMILY_SHARE", "share-2026.12",
                "{\"level\":\"" + level + "\",\"recipientGuardianId\":\"" + recipient + "\"}", "");
    }

    private static String body(String type, String version, String scope, String extra) {
        return "{\"consentType\":\"" + type + "\",\"policyVersion\":\"" + version + "\",\"scope\":" + scope + extra + "}";
    }

    private java.util.List<String> connectionStatuses(UUID user) {
        return jdbc.queryForList("SELECT status FROM finance_connections WHERE user_id = ? ORDER BY institution_code",
                String.class, user.toString());
    }

    private java.util.List<String> activeTypes(UUID user) {
        return jdbc.queryForList("""
                SELECT consent_type FROM finance_consents
                WHERE family_id = ? AND user_id = ? AND revoked_at IS NULL ORDER BY consent_type
                """, String.class, family, user.toString());
    }
}
