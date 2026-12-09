package com.woori.childasset;

import static com.woori.childasset.Be1TestSupport.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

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

import com.jayway.jsonpath.JsonPath;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Tag("integration")
class Be1FamilyIntegrationTests {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private Be1TestSupport support;

    @BeforeEach
    void setUp() {
        support = new Be1TestSupport(jdbc);
    }

    @AfterEach
    void tearDown() {
        support.cleanup();
    }

    @Test
    void unauthenticatedRequestGetsCommonErrorJson() throws Exception {
        mvc.perform(post("/api/v1/families"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.traceId").isNotEmpty())
                .andExpect(header().exists("X-Trace-Id"));
        // The demo header works only under the local profile.
        UUID a = support.guardian("보호자A");
        mvc.perform(post("/api/v1/families").header("X-Demo-Guardian-Id", a.toString()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void createsFamilyOnceAndHidesOtherFamilies() throws Exception {
        UUID a = support.guardian("보호자A");
        UUID outsider = support.guardian("외부인");
        String family = createFamily(a);

        mvc.perform(post("/api/v1/families").with(as(a)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_IN_FAMILY"));
        mvc.perform(get("/api/v1/families/{id}", family).with(as(a)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.myRole").value("OWNER"))
                .andExpect(jsonPath("$.data.members.length()").value(1))
                .andExpect(jsonPath("$.data.pendingInvitation").isEmpty());
        mvc.perform(get("/api/v1/families/{id}", family).with(as(outsider)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(get("/api/v1/families/{id}", UUID.randomUUID()).with(as(a)))
                .andExpect(status().isForbidden());
    }

    @Test
    void savesOwnRelationshipWithoutChangingFamilyRole() throws Exception {
        UUID owner = support.guardian("보호자A");
        UUID outsider = support.guardian("외부인");
        String family = createFamily(owner);
        String path = "/api/v1/families/{id}/members/me/relationship";

        for (String invalid : List.of("{}", "{\"relationship\":\"OWNER\"}", "{\"relationship\":0}")) {
            mvc.perform(put(path, family).with(as(owner)).contentType(MediaType.APPLICATION_JSON).content(invalid))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_INPUT"));
        }

        for (String relationship : List.of("MOTHER", "FATHER", "FATHER")) {
            String body = "{\"relationship\":\"%s\"}".formatted(relationship);
            mvc.perform(put(path, family).with(as(outsider)).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isForbidden());
            mvc.perform(put(path, family).with(as(owner)).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.myRole").value("OWNER"))
                    .andExpect(jsonPath("$.data.members[0].relationship").value(relationship));
        }

        mvc.perform(get("/api/v1/families/{id}", family).with(as(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.members[0].relationship").value("FATHER"));
        mvc.perform(delete("/api/v1/families/{id}/members/me", family).with(as(owner)))
                .andExpect(status().isNoContent());
        mvc.perform(put(path, family).with(as(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"relationship\":\"MOTHER\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void receivedInvitationIsVisibleAndAcceptableOnlyToItsInvitee() throws Exception {
        UUID owner = support.guardian("보호자A");
        UUID invitee = support.guardian("보호자B");
        UUID other = support.guardian("보호자C");
        String family = createFamily(owner);
        String invitation = invite(owner, family, Be1TestSupport.email(invitee))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String invitationId = JsonPath.read(invitation, "$.data.invitationId");
        String receivedPath = "/api/v1/family-invitations/received";
        String acceptPath = "/api/v1/family-invitations/{id}/accept";

        mvc.perform(get(receivedPath).with(as(other)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(get(receivedPath).with(as(invitee)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].invitationId").value(invitationId))
                .andExpect(jsonPath("$.data[0].inviteToken").doesNotExist());
        mvc.perform(post(acceptPath, invitationId).with(as(other)))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(post(acceptPath, invitationId).with(as(invitee)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.familyId").value(family));
        mvc.perform(get(receivedPath).with(as(invitee)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
    }

    @Test
    void inviteAcceptAndCapacityRules() throws Exception {
        UUID a = support.guardian("보호자A");
        UUID b = support.guardian("보호자B");
        UUID c = support.guardian("보호자C");
        String family = createFamily(a);

        invite(a, family, Be1TestSupport.email(a)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVITEE_NOT_ELIGIBLE"));
        invite(a, family, "nobody-" + UUID.randomUUID() + "@example.test")
                .andExpect(jsonPath("$.code").value("INVITEE_NOT_ELIGIBLE"));

        String token = inviteToken(a, family, "  " + Be1TestSupport.email(b).toUpperCase() + " ");
        String hash = jdbc.queryForObject("SELECT token_hash FROM family_invitations WHERE family_id = ? AND status = 'PENDING'",
                String.class, family);
        assertThat(hash).hasSize(64).doesNotContain(token);

        accept(c, token).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVITATION_INVALID"));
        accept(b, token).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.familyId").value(family))
                .andExpect(jsonPath("$.data.membershipStatus").value("ACTIVE"));
        accept(b, token).andExpect(jsonPath("$.code").value("INVITATION_INVALID"));

        mvc.perform(get("/api/v1/families/{id}", family).with(as(b)))
                .andExpect(jsonPath("$.data.myRole").value("INVITED_GUARDIAN"))
                .andExpect(jsonPath("$.data.members.length()").value(2))
                .andExpect(jsonPath("$.data.pendingInvitation").isEmpty());
        invite(b, family, Be1TestSupport.email(c)).andExpect(status().isForbidden());
        invite(a, family, Be1TestSupport.email(c)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FAMILY_FULL"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_consents WHERE family_id = ?", Integer.class, family))
                .isZero();
    }

    @Test
    void expiredInvitationIsRejectedAndNewInviteCancelsPrevious() throws Exception {
        UUID a = support.guardian("보호자A");
        UUID b = support.guardian("보호자B");
        String family = createFamily(a);
        String first = inviteToken(a, family, Be1TestSupport.email(b));
        String second = inviteToken(a, family, Be1TestSupport.email(b));

        accept(b, first).andExpect(jsonPath("$.code").value("INVITATION_INVALID"));
        jdbc.update("UPDATE family_invitations SET expires_at = UTC_TIMESTAMP(6) WHERE family_id = ? AND status = 'PENDING'",
                family);
        mvc.perform(get("/api/v1/families/{id}", family).with(as(a)))
                .andExpect(jsonPath("$.data.pendingInvitation.status").value("EXPIRED"));
        accept(b, second).andExpect(jsonPath("$.code").value("INVITATION_INVALID"));
    }

    @Test
    void concurrentAcceptAddsOnlyOneMember() throws Exception {
        UUID a = support.guardian("보호자A");
        UUID b = support.guardian("보호자B");
        String family = createFamily(a);
        String token = inviteToken(a, family, Be1TestSupport.email(b));

        var start = new CountDownLatch(1);
        Callable<Integer> call = () -> {
            start.await();
            return accept(b, token).andReturn().getResponse().getStatus();
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(call);
            var second = pool.submit(call);
            start.countDown();
            List<Integer> statuses = new ArrayList<>(List.of(first.get(), second.get()));
            assertThat(statuses).containsExactlyInAnyOrder(200, 422);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM family_members WHERE family_id = ? AND status = 'ACTIVE'",
                Integer.class, family)).isEqualTo(2);
    }

    @Test
    void ownerLeaveTransfersOwnershipAndLastLeaveDeactivatesFamily() throws Exception {
        UUID a = support.guardian("보호자A");
        UUID b = support.guardian("보호자B");
        String family = createFamily(a);
        accept(b, inviteToken(a, family, Be1TestSupport.email(b))).andExpect(status().isOk());

        mvc.perform(delete("/api/v1/families/{id}/members/me", family).with(as(a)))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/families/{id}", family).with(as(a))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/families/{id}", family).with(as(b)))
                .andExpect(jsonPath("$.data.myRole").value("OWNER"))
                .andExpect(jsonPath("$.data.members.length()").value(1));
        mvc.perform(delete("/api/v1/families/{id}/members/me", family).with(as(a)))
                .andExpect(status().isForbidden());

        // B invites A back, then B (last owner) leaves before A accepts: the family is inactive.
        String rejoin = inviteToken(b, family, Be1TestSupport.email(a));
        mvc.perform(delete("/api/v1/families/{id}/members/me", family).with(as(b)))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT status FROM family_invitations WHERE family_id = ? ORDER BY created_at DESC LIMIT 1",
                String.class, family)).isEqualTo("CANCELED");
        accept(a, rejoin).andExpect(jsonPath("$.code").value("INVITATION_INVALID"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM family_members WHERE family_id = ? AND status = 'ACTIVE'",
                Integer.class, family)).isZero();
    }

    @Test
    void leftGuardianCanRejoinWithNewInvitation() throws Exception {
        UUID a = support.guardian("보호자A");
        UUID b = support.guardian("보호자B");
        String family = createFamily(a);
        accept(b, inviteToken(a, family, Be1TestSupport.email(b))).andExpect(status().isOk());
        mvc.perform(delete("/api/v1/families/{id}/members/me", family).with(as(b))).andExpect(status().isNoContent());

        accept(b, inviteToken(a, family, Be1TestSupport.email(b))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT role FROM family_members WHERE family_id = ? AND user_id = ? AND status = 'ACTIVE'",
                String.class, family, b.toString())).isEqualTo("INVITED_GUARDIAN");
    }

    private String createFamily(UUID owner) throws Exception {
        String body = mvc.perform(post("/api/v1/families").with(as(owner)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.myRole").value("OWNER"))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.familyId");
    }

    private org.springframework.test.web.servlet.ResultActions invite(UUID actor, String family, String email)
            throws Exception {
        return mvc.perform(post("/api/v1/families/{id}/invitations", family).with(as(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"inviteeEmail\":\"" + email + "\"}"));
    }

    private String inviteToken(UUID actor, String family, String email) throws Exception {
        String body = invite(actor, family, email)
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.inviteToken");
    }

    private org.springframework.test.web.servlet.ResultActions accept(UUID actor, String token) throws Exception {
        return mvc.perform(post("/api/v1/family-invitations/accept").with(as(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\"}"));
    }
}
