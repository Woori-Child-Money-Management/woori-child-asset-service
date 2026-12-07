package com.woori.childasset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;
import com.woori.childasset.consent.api.AllowedSource;
import com.woori.childasset.consent.api.FinanceAccessApi;
import com.woori.childasset.global.config.LocalDemoDataInitializer;

/** Demo scenario of README §7 step 6 with the local seed and the X-Demo-Guardian-Id header. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@Import(TestcontainersConfiguration.class)
@Tag("integration")
class Be1LocalDemoIntegrationTests {
    private static final String HEADER = "X-Demo-Guardian-Id";
    private static final UUID A = UUID.fromString("b1000000-0000-4000-8000-00000000000a");
    private static final UUID B = UUID.fromString("b1000000-0000-4000-8000-00000000000b");
    private static final UUID C = UUID.fromString("b1000000-0000-4000-8000-00000000000c");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private LocalDemoDataInitializer initializer;

    @Autowired
    private FinanceAccessApi finance;

    private String familyId;

    @AfterEach
    void resetDemoState() {
        if (familyId != null) {
            jdbc.update("DELETE FROM finance_consents WHERE family_id = ?", familyId);
            jdbc.update("DELETE FROM family_invitations WHERE family_id = ?", familyId);
            jdbc.update("DELETE FROM family_members WHERE family_id = ?", familyId);
            jdbc.update("DELETE FROM families WHERE id = ?", familyId);
        }
        jdbc.update("""
                UPDATE finance_connections SET status = 'AVAILABLE', connected_at = NULL, expires_at = NULL,
                       disconnected_at = NULL WHERE user_id IN (?, ?)
                """, A.toString(), B.toString());
    }

    @Test
    void demoAnalysisEndpointIsAbsentWhenAnalysisIsDisabled() throws Exception {
        mvc.perform(post("/api/v1/families/{id}/demo-finance-analyses", UUID.randomUUID())
                        .header(HEADER, A.toString())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"period\":\"BASELINE\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void seedIsIdempotentAndHasNoPasswords() {
        initializer.run(new DefaultApplicationArguments());
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM users WHERE id IN (?, ?, ?) AND password_hash IS NULL AND status = 'ACTIVE'
                """, Integer.class, A.toString(), B.toString(), C.toString())).isEqualTo(3);
        assertThat(jdbc.queryForList("""
                SELECT CONCAT(user_id, '/', institution_code, '/', JSON_UNQUOTE(JSON_EXTRACT(resource_keys, '$[0]')))
                FROM finance_connections WHERE user_id IN (?, ?, ?)
                """, String.class, A.toString(), B.toString(), C.toString()))
                .containsExactlyInAnyOrder(A + "/MOCK_BANK/DEMO-BANK-0", A + "/MOCK_CARD/DEMO-CARD",
                        B + "/MOCK_BANK/DEMO-BANK-1");
    }

    @Test
    void demoHeaderRunsTheFamilyAndConsentScenario() throws Exception {
        mvc.perform(post("/api/v1/families").header(HEADER, "not-a-uuid")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/families").header(HEADER, UUID.randomUUID().toString()))
                .andExpect(status().isUnauthorized());

        String created = call(post("/api/v1/families"), A).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        familyId = JsonPath.read(created, "$.data.familyId");
        String invited = call(post("/api/v1/families/{id}/invitations", familyId)
                .contentType(MediaType.APPLICATION_JSON).content("{\"inviteeEmail\":\"guardian-b@demo.woori.test\"}"), A)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        call(post("/api/v1/family-invitations/accept").contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + JsonPath.read(invited, "$.data.inviteToken") + "\"}"), B)
                .andExpect(status().isOk());

        call(get("/api/v1/finance-connections/me"), A).andExpect(jsonPath("$.data.items.length()").value(2));
        call(get("/api/v1/finance-connections/me"), C).andExpect(jsonPath("$.data.items.length()").value(0));

        consent(A, "MYDATA_CONNECTION", "mydata-2026.12", """
                {"sources":[{"institutionCode":"MOCK_BANK","sector":"BANK","dataTypes":["BANK_TRANSACTION"]},
                            {"institutionCode":"MOCK_CARD","sector":"CARD","dataTypes":["CARD_STATEMENT"]}]}""");
        consent(A, "ANALYSIS", "analysis-2026.12", "{}");
        consent(B, "MYDATA_CONNECTION", "mydata-2026.12", """
                {"sources":[{"institutionCode":"MOCK_BANK","sector":"BANK","dataTypes":["BANK_TRANSACTION"]}]}""");
        consent(B, "ANALYSIS", "analysis-2026.12", "{}");

        var access = finance.getFinanceAccess(A, UUID.fromString(familyId));
        assertThat(access.guardian(A).orElseThrow().allowedSources()).extracting(AllowedSource::subjectKey)
                .containsOnly("3c59f1ef-a656-586c-9d7e-7374aebdc9ef").hasSize(2);
        assertThat(access.guardian(B).orElseThrow().allowedSources()).extracting(AllowedSource::accountKeys)
                .containsExactly(java.util.Set.of("DEMO-BANK-1"));
    }

    private ResultActions call(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                               UUID guardian) throws Exception {
        return mvc.perform(request.header(HEADER, guardian.toString()));
    }

    private void consent(UUID guardian, String type, String version, String scope) throws Exception {
        call(post("/api/v1/families/{id}/finance-consents", familyId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"consentType\":\"" + type + "\",\"policyVersion\":\"" + version + "\",\"scope\":" + scope + "}"),
                guardian).andExpect(status().isCreated());
    }
}
