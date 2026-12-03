package com.woori.childasset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.woori.childasset.planreview.notification.NotificationDevices;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties={"be4.push.token-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=","be4.push.poll-delay-ms=3600000"})
@Import(TestcontainersConfiguration.class)
@Tag("integration")
@AutoConfigureMockMvc
class NotificationDeviceIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired NotificationDevices devices;
    @MockitoBean JwtDecoder be1Decoder;
    @MockitoBean NotificationDevices.Recipients recipients;
    UUID owner=UUID.randomUUID(), other=UUID.randomUUID(), device=UUID.randomUUID(), family=UUID.randomUUID();
    final UUID baselineId = UUID.randomUUID();
    String path="/api/v1/me/notification-devices/"+device;
    String token=UUID.randomUUID().toString();

    @BeforeEach void identities() {
        new PlanReviewTestData(db).baseline(family, baselineId, 500000, owner, other);
        for (var id : List.of(owner, other)) {
            when(be1Decoder.decode(id.toString())).thenReturn(Jwt.withTokenValue(id.toString())
                    .header("alg", "HS256").subject(id.toString()).build());
        }
        when(recipients.eligibleGuardians(family,"scope")).thenReturn(Set.of(owner));
    }

    MockHttpServletRequestBuilder registration(String path, String token) {
        return put(path).contentType("application/json")
                .content("{\"pushToken\":\""+token+"\",\"platform\":\"ANDROID\"}");
    }

    @Test void authenticatedLifecycleAndOwnership() throws Exception {
        mvc.perform(registration(path,token)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        when(be1Decoder.decode("expired")).thenThrow(new BadJwtException("Expired"));
        mvc.perform(registration(path,token).header("Authorization","Bearer expired"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(delete(path)).andExpect(status().isUnauthorized());
        var first=mvc.perform(registration(path,token).header("Authorization","Bearer "+owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.deviceId").value(device.toString()))
                .andExpect(jsonPath("$.data.registeredAt").isString()).andReturn().getResponse().getContentAsString();
        assertThat(first).doesNotContain(token);
        assertThat(db.queryForObject("SELECT platform FROM notification_devices WHERE id=? AND user_id=?",
                String.class, device.toString(), owner.toString())).isEqualTo("ANDROID");
        mvc.perform(registration(path,token).header("Authorization","Bearer "+owner))
                .andExpect(content().string(first));
        mvc.perform(registration(path,"foreign").header("Authorization","Bearer "+other)).andExpect(status().isForbidden());
        mvc.perform(delete(path).header("Authorization","Bearer "+other)).andExpect(status().isForbidden());
        mvc.perform(registration(path+"1",token).header("Authorization","Bearer "+owner)).andExpect(status().isBadRequest());
        mvc.perform(registration("/api/v1/me/notification-devices/"+UUID.randomUUID(),token)
                .header("Authorization","Bearer "+other)).andExpect(status().isConflict());
        mvc.perform(registration(path," ").header("Authorization","Bearer "+owner)).andExpect(status().isBadRequest());
        assertThat(devices.recipient(family,"scope")).contains(device);
        UUID event=UUID.randomUUID();
        db.update("""
                INSERT INTO review_events(id,family_id,scope_key,baseline_analysis_id,direction,streak_start_month,
                detected_month,status) VALUES(?,?,'scope',?,'DECREASE','2026-01-01','2026-03-01','OPEN')
                """,event.toString(),family.toString(),baselineId.toString());
        db.update("INSERT INTO push_deliveries(event_id,device_id,status) VALUES(?,?,'ACCEPTED')",event.toString(),device.toString());
        assertThat(devices.authorizedToken(event,device)).contains(token);
        String rotated=UUID.randomUUID().toString();
        mvc.perform(registration(path,rotated).header("Authorization","Bearer "+owner)).andExpect(status().isOk());
        assertThat(devices.authorizedToken(event,device)).contains(rotated);
        assertThat(db.queryForObject("SELECT encrypted_token FROM notification_devices WHERE id=?",byte[].class,
                device.toString())).isNotEqualTo(rotated.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        when(recipients.eligibleGuardians(family,"scope")).thenReturn(Set.of());
        assertThat(devices.authorizedToken(event,device)).isEmpty();
        when(recipients.eligibleGuardians(family,"scope")).thenReturn(Set.of(owner));
        for(int retry=0;retry<2;retry++)
            mvc.perform(delete(path).header("Authorization","Bearer "+owner)).andExpect(status().isNoContent())
                    .andExpect(content().string(""));
        assertThat(devices.recipient(family,"scope")).isEmpty();
        assertThat(devices.authorizedToken(event,device)).isEmpty();
        mvc.perform(registration(path,rotated).header("Authorization","Bearer "+owner)).andExpect(status().isOk());
        assertThat(devices.recipient(family,"scope")).contains(device);
    }
}
