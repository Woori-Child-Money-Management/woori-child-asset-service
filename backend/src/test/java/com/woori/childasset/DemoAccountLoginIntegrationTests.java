package com.woori.childasset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;

import jakarta.servlet.http.Cookie;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = {"auth.enabled=true", "household-finance.analysis.enabled=true",
        "household-finance.analysis.jdbc-enabled=true"})
@AutoConfigureMockMvc
@ActiveProfiles("local")
@Import(TestcontainersConfiguration.class)
@Tag("integration")
class DemoAccountLoginIntegrationTests {
    private static final String MOM_ID = "d2be2612-0000-4000-8000-000000000011";
    private static final String DAD_ID = "d2be2612-0000-4000-8000-000000000012";
    private static final String FAMILY_ID = "d2be2612-0000-4000-8000-000000000001";
    private static final String MOM = "mom@example.test";
    private static final String DAD = "dad@example.test";
    private static final String PASSWORD = UUID.randomUUID().toString();
    private static final byte[] JWT_KEY = new SecureRandom().generateSeed(32);

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired JwtEncoder tokens;

    @DynamicPropertySource
    static void secrets(DynamicPropertyRegistry properties) {
        properties.add("JWT_SECRET", () -> Base64.getEncoder().encodeToString(JWT_KEY));
        properties.add("DEMO_ACCOUNT_PASSWORD", () -> PASSWORD);
    }

    @Test
    void existingDemoAccountsSignInAndRetainFamilyMembership() throws Exception {
        var mom = login("  " + MOM.toUpperCase(java.util.Locale.ROOT) + "  ", PASSWORD)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.guardianId").value(MOM_ID))
                .andReturn().getResponse();
        String accessToken = JsonPath.read(mom.getContentAsString(), "$.data.accessToken");
        var jwt = NimbusJwtDecoder.withSecretKey(new SecretKeySpec(JWT_KEY, "HmacSHA256"))
                .macAlgorithm(MacAlgorithm.HS256).build().decode(accessToken);
        mvc.perform(me(accessToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.guardianId").value(MOM_ID))
                .andExpect(jsonPath("$.data.displayName").value("이서윤"))
                .andExpect(jsonPath("$.data.families[0].familyId").value(FAMILY_ID))
                .andExpect(jsonPath("$.data.families[0].role").value("OWNER"));
        assertThat(jwt.getSubject()).isEqualTo(MOM_ID);
        assertThat(jwt.getAudience()).containsExactly("child-asset-api");
        assertThat(jwt.getExpiresAt()).isEqualTo(jwt.getIssuedAt().plusSeconds(900));

        String refreshHeader = refreshHeader(mom);
        assertThat(refreshHeader).contains("HttpOnly", "Secure", "SameSite=Lax", "Path=/api/v1/auth");
        String refresh = refreshValue(mom);
        String hash = tokenHash(refresh);
        assertThat(jdbc.sql("SELECT token_hash FROM refresh_tokens WHERE session_id = :session")
                .param("session", jwt.getClaimAsString("sid")).query(String.class).single()).isEqualTo(hash);
        assertThat(mom.getContentAsString()).doesNotContain(refresh);

        int sessionsBeforeFailure = sessionCount();
        login(MOM, "wrong-password", new Cookie("child_asset_refresh", refresh))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        assertThat(sessionCount()).isEqualTo(sessionsBeforeFailure);
        assertThat(revokedSessions(jwt.getClaimAsString("sid"))).isZero();

        var dad = login(DAD, PASSWORD, new Cookie("child_asset_refresh", refresh))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.guardianId").value(DAD_ID))
                .andReturn().getResponse();
        String dadToken = JsonPath.read(dad.getContentAsString(), "$.data.accessToken");
        mvc.perform(me(dadToken).param("guardianId", MOM_ID)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.guardianId").value(DAD_ID))
                .andExpect(jsonPath("$.data.displayName").value("김도현"))
                .andExpect(jsonPath("$.data.families").isEmpty());
        mvc.perform(me(accessToken)).andExpect(status().isUnauthorized());
        assertThat(revokedSessions(jwt.getClaimAsString("sid"))).isOne();
        assertThat(jdbc.sql("""
                SELECT role FROM family_members WHERE family_id = :family AND user_id = :user AND status = 'ACTIVE'
                """).param("family", FAMILY_ID).param("user", MOM_ID).query(String.class).single()).isEqualTo("OWNER");
    }

    @Test
    void missingCsrfAndUnknownAccountAreRejectedWithoutSessions() throws Exception {
        int before = sessionCount();
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(credentials(MOM, PASSWORD)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        login("unknown@example.test", PASSWORD)
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        login("standard-be2-mom@example.test", PASSWORD).andExpect(status().isUnauthorized());
        login("standard-be2-dad@example.test", PASSWORD).andExpect(status().isUnauthorized());
        assertThat(sessionCount()).isEqualTo(before);
    }

    @Test
    void meValidatesBearerClaimsAndDoesNotAcceptTheDemoHeader() throws Exception {
        mvc.perform(get("/api/v1/me").header("X-Demo-Guardian-Id", MOM_ID))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(get("/api/v1/review-events/{eventId}", UUID.randomUUID()).header("X-Demo-Guardian-Id", MOM_ID))
                .andExpect(status().isUnauthorized());

        var login = login(MOM, PASSWORD).andExpect(status().isOk()).andReturn().getResponse();
        String token = JsonPath.read(login.getContentAsString(), "$.data.accessToken");
        var jwt = NimbusJwtDecoder.withSecretKey(new SecretKeySpec(JWT_KEY, "HmacSHA256")).build().decode(token);
        String sid = jwt.getClaimAsString("sid");
        Instant now = Instant.now();
        mvc.perform(me(token.substring(0, token.lastIndexOf('.') + 1) + "invalid-signature"))
                .andExpect(status().isUnauthorized());
        mvc.perform(me(sign(MOM_ID, sid, "wrong-issuer", "child-asset-api", now.plusSeconds(600))))
                .andExpect(status().isUnauthorized());
        mvc.perform(me(sign(MOM_ID, sid, "child-asset-service", "wrong-audience", now.plusSeconds(600))))
                .andExpect(status().isUnauthorized());
        mvc.perform(me(sign(MOM_ID, sid, "child-asset-service", "child-asset-api", now.minusSeconds(1))))
                .andExpect(status().isUnauthorized());
        mvc.perform(me(sign(DAD_ID, sid, "child-asset-service", "child-asset-api", now.plusSeconds(600))))
                .andExpect(status().isUnauthorized());
        jdbc.sql("UPDATE auth_sessions SET expires_at = UTC_TIMESTAMP(6) WHERE id = :id")
                .param("id", sid).update();
        mvc.perform(me(token)).andExpect(status().isUnauthorized());
    }

    @Test
    void refreshRotatesTokensAndReplayingThePreviousCookieRevokesTheSession() throws Exception {
        var signedIn = login(MOM, PASSWORD).andExpect(status().isOk()).andReturn().getResponse();
        String beforeAccess = accessToken(signedIn);
        String beforeRefresh = refreshValue(signedIn);
        var before = decode(beforeAccess);
        String sid = before.getClaimAsString("sid");
        LocalDateTime originalExpiry = jdbc.sql("SELECT expires_at FROM auth_sessions WHERE id = :id")
                .param("id", sid).query(LocalDateTime.class).single();

        var rotated = refresh(beforeRefresh).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.guardianId").value(MOM_ID))
                .andExpect(jsonPath("$.data.tokenType").value("Bearer")).andReturn().getResponse();
        String afterAccess = accessToken(rotated);
        String afterRefresh = refreshValue(rotated);
        assertThat(afterAccess).isNotEqualTo(beforeAccess);
        assertThat(afterRefresh).isNotEqualTo(beforeRefresh);
        assertThat(decode(afterAccess).getClaimAsString("sid")).isEqualTo(sid);
        assertThat(jdbc.sql("SELECT expires_at FROM refresh_tokens WHERE token_hash = :hash AND used_at IS NULL")
                .param("hash", tokenHash(afterRefresh)).query(LocalDateTime.class).single()).isEqualTo(originalExpiry);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM refresh_tokens WHERE token_hash = :hash AND used_at IS NOT NULL")
                .param("hash", tokenHash(beforeRefresh)).query(Integer.class).single()).isOne();
        mvc.perform(me(afterAccess)).andExpect(status().isOk());

        var replay = refresh(beforeRefresh).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED")).andReturn().getResponse();
        assertThat(refreshHeader(replay)).contains("Max-Age=0");
        assertThat(revokedSessions(sid)).isOne();
        mvc.perform(me(beforeAccess)).andExpect(status().isUnauthorized());
        mvc.perform(me(afterAccess)).andExpect(status().isUnauthorized());
        refresh(afterRefresh).andExpect(status().isUnauthorized());
        assertThat(jdbc.sql("SELECT COUNT(*) FROM refresh_tokens WHERE session_id = :id")
                .param("id", sid).query(Integer.class).single()).isEqualTo(2);
    }

    @Test
    void refreshRequiresCsrfAndKeepsTheOriginalExpiry() throws Exception {
        var signedIn = login(DAD, PASSWORD).andExpect(status().isOk()).andReturn().getResponse();
        String original = refreshValue(signedIn);
        String sid = decode(accessToken(signedIn)).getClaimAsString("sid");
        mvc.perform(post("/api/v1/auth/refresh").secure(true).cookie(new Cookie("child_asset_refresh", original)))
                .andExpect(status().isForbidden());
        LocalDateTime shortenedExpiry = LocalDateTime.ofInstant(
                Instant.now().plusSeconds(90).truncatedTo(java.time.temporal.ChronoUnit.SECONDS), ZoneOffset.UTC);
        jdbc.sql("UPDATE auth_sessions SET expires_at = :expires WHERE id = :id")
                .param("id", sid).param("expires", shortenedExpiry).update();

        var rotated = refresh(original).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(decode(accessToken(rotated)).getExpiresAt()).isEqualTo(shortenedExpiry.toInstant(ZoneOffset.UTC));
        assertThat(jdbc.sql("SELECT expires_at FROM auth_sessions WHERE id = :id")
                .param("id", sid).query(LocalDateTime.class).single()).isEqualTo(shortenedExpiry);
    }

    @Test
    void logoutClearsRefreshCookieAndRejectsExistingAccessToken() throws Exception {
        var signedIn = login(MOM, PASSWORD).andExpect(status().isOk()).andReturn().getResponse();
        String access = accessToken(signedIn);
        String refresh = refreshValue(signedIn);
        String sid = decode(access).getClaimAsString("sid");
        mvc.perform(me(access)).andExpect(status().isOk());

        var loggedOut = logout(new Cookie("child_asset_refresh", refresh)).andExpect(status().isNoContent())
                .andReturn().getResponse();
        assertThat(loggedOut.getContentAsString()).isEmpty();
        assertThat(refreshHeader(loggedOut))
                .startsWith("child_asset_refresh=;")
                .contains("Max-Age=0", "Path=/api/v1/auth", "HttpOnly", "Secure", "SameSite=Lax");
        assertThat(revokedSessions(sid)).isOne();
        mvc.perform(me(access)).andExpect(status().isUnauthorized());
        refresh(refresh).andExpect(status().isUnauthorized());
        logout(new Cookie("child_asset_refresh", refresh)).andExpect(status().isNoContent());
        logout().andExpect(status().isNoContent());
    }

    @Test
    void logoutRequiresCsrfAndAcceptsPreviousRefreshCookieFromTheSameSession() throws Exception {
        var signedIn = login(DAD, PASSWORD).andExpect(status().isOk()).andReturn().getResponse();
        String earlierRefresh = refreshValue(signedIn);
        var rotated = refresh(earlierRefresh).andExpect(status().isOk()).andReturn().getResponse();
        String currentAccess = accessToken(rotated);
        String sid = decode(currentAccess).getClaimAsString("sid");

        mvc.perform(post("/api/v1/auth/logout").secure(true)
                        .cookie(new Cookie("child_asset_refresh", earlierRefresh)))
                .andExpect(status().isForbidden());
        assertThat(revokedSessions(sid)).isZero();
        mvc.perform(me(currentAccess)).andExpect(status().isOk());

        logout(new Cookie("child_asset_refresh", earlierRefresh)).andExpect(status().isNoContent());
        assertThat(revokedSessions(sid)).isOne();
        mvc.perform(me(currentAccess)).andExpect(status().isUnauthorized());
        refresh(refreshValue(rotated)).andExpect(status().isUnauthorized());
    }

    private ResultActions logout(Cookie... cookies) throws Exception {
        var request = withCsrf(post("/api/v1/auth/logout").secure(true));
        if (cookies.length > 0) {
            request.cookie(cookies);
        }
        return mvc.perform(request);
    }

    private ResultActions refresh(String rawToken) throws Exception {
        return mvc.perform(withCsrf(post("/api/v1/auth/refresh").secure(true))
                .cookie(new Cookie("child_asset_refresh", rawToken)));
    }

    private static String accessToken(MockHttpServletResponse response) throws Exception {
        return JsonPath.read(response.getContentAsString(), "$.data.accessToken");
    }

    private static String refreshHeader(MockHttpServletResponse response) {
        return response.getHeaders(HttpHeaders.SET_COOKIE).stream()
                .filter(header -> header.startsWith("child_asset_refresh=")).findFirst().orElseThrow();
    }

    private static String refreshValue(MockHttpServletResponse response) {
        return refreshHeader(response).split(";", 2)[0].substring("child_asset_refresh=".length());
    }

    private static String tokenHash(String token) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(StandardCharsets.UTF_8)));
    }

    private static org.springframework.security.oauth2.jwt.Jwt decode(String token) {
        return NimbusJwtDecoder.withSecretKey(new SecretKeySpec(JWT_KEY, "HmacSHA256")).build().decode(token);
    }

    private String sign(String sub, String sid, String issuer, String audience, Instant expiry) {
        var claims = JwtClaimsSet.builder().subject(sub).claim("sid", sid).issuer(issuer)
                .audience(List.of(audience)).issuedAt(Instant.now().minusSeconds(60)).expiresAt(expiry).build();
        return tokens.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder me(String token) {
        return get("/api/v1/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private ResultActions login(String email, String password, Cookie... cookies) throws Exception {
        var request = withCsrf(post("/api/v1/auth/login").secure(true))
                .contentType(MediaType.APPLICATION_JSON).content(credentials(email, password));
        if (cookies.length > 0) {
            request.cookie(cookies);
        }
        return mvc.perform(request);
    }

    private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder request) throws Exception {
        var response = mvc.perform(get("/api/v1/auth/csrf").secure(true)).andExpect(status().isOk())
                .andReturn().getResponse();
        Cookie csrf = response.getCookie("XSRF-TOKEN");
        assertThat(csrf).isNotNull();
        return request.cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue());
    }

    private static String credentials(String email, String password) {
        return "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password);
    }

    private int sessionCount() {
        return jdbc.sql("SELECT COUNT(*) FROM auth_sessions").query(Integer.class).single();
    }

    private int revokedSessions(String sessionId) {
        return jdbc.sql("SELECT COUNT(*) FROM auth_sessions WHERE id = :id AND revoked_at IS NOT NULL")
                .param("id", sessionId).query(Integer.class).single();
    }
}
