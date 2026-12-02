package com.woori.localbackend;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

import com.woori.childasset.ChildAssetServiceApplication;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisController;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AccessSnapshot;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AnalysisFailure;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.FailureCode;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.Outcome;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.RequestKey;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Grant;
import com.woori.childasset.householdfinance.collection.CollectionAccess.Sector;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService;
import com.woori.childasset.householdfinance.collection.MockMyDataClient;

@TestConfiguration(proxyBeanMethods = false)
public class LocalBackendApplication {
    private static final String DATABASE_EXCLUSIONS = String.join(",",
            "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
            "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration",
            "org.springframework.boot.data.jpa.autoconfigure.DataJpaRepositoriesAutoConfiguration",
            "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration");
    public static final UUID FAMILY = UUID.fromString("10000000-0000-0000-0000-000000000001");
    public static final UUID NO_CONSENT_FAMILY = UUID.fromString("10000000-0000-0000-0000-000000000002");
    public static final String TOKEN = "be2-h01-demo";
    private static final UUID ACTOR = UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final String SUBJECT_A = "3c59f1ef-a656-586c-9d7e-7374aebdc9ef";
    private static final String SUBJECT_B = "9905b8b9-e228-5e85-b25d-497aa0bba9f9";
    private static final AccessSnapshot ACCESS = new AccessSnapshot("demo", 2, false,
            Set.of(SUBJECT_A, SUBJECT_B), Map.of());
    private static final List<Grant> GRANTS = List.of(
            new Grant(SUBJECT_A, "MOCK_BANK", Sector.BANK, Set.of("DEMO-BANK-0")),
            new Grant(SUBJECT_B, "MOCK_BANK", Sector.BANK, Set.of("DEMO-BANK-1")),
            new Grant(SUBJECT_A, "MOCK_CARD", Sector.CARD, Set.of("DEMO-CARD")));

    public static void main(String[] args) {
        SpringApplication.from(ChildAssetServiceApplication::main)
                .with(LocalBackendApplication.class)
                .run("--server.address=127.0.0.1", "--server.port=8080",
                        "--spring.autoconfigure.exclude=" + DATABASE_EXCLUSIONS,
                        "--household-finance.analysis.enabled=true");
    }

    @Bean
    FinanceAnalysisService financeAnalysisService(
            @Value("${mock.mydata.base-url:http://127.0.0.1:8081}") URI mockServer,
            @Value("${mock.analysis.instant:2026-04-01T01:00:00Z}") Instant instant) {
        var clock = Clock.fixed(instant, ZoneId.of("Asia/Seoul"));
        var collector = new FinanceCollectionService((actor, family, from, to) ->
                FAMILY.equals(family) && ACTOR.equals(actor) ? GRANTS : List.of(), new MockMyDataClient(mockServer), clock);
        return new FinanceAnalysisService(collector, (actor, family) -> {
            if (!ACTOR.equals(actor) || (!FAMILY.equals(family) && !NO_CONSENT_FAMILY.equals(family))) {
                throw new AnalysisFailure(FailureCode.FORBIDDEN);
            }
            return ACCESS;
        }, inMemoryDrafts(), (actor, family) -> Optional.empty());
    }

    static FinanceAnalysisService.DraftStore inMemoryDrafts() {
        record Replay(AccessSnapshot access, Outcome result) {}
        var entries = new ConcurrentHashMap<RequestKey, Replay>();
        return (key, access, emptyBody, create) -> entries.compute(key, (ignored, existing) -> {
            if (!emptyBody) {
                throw new AnalysisFailure(existing == null ? FailureCode.INVALID_INPUT : FailureCode.IDEMPOTENCY_CONFLICT);
            }
            if (existing != null && !existing.access().equals(access)) {
                throw new AnalysisFailure(FailureCode.STALE_CONTEXT);
            }
            return existing != null ? existing : new Replay(access, create.get());
        }).result();
    }

    @Bean
    @Order(0)
    SecurityFilterChain demoSecurity(HttpSecurity http) throws Exception {
        return http.securityMatcher(FinanceAnalysisController.PATH)
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, FinanceAnalysisController.PATH).authenticated()
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth.jwt(Customizer.withDefaults()))
                .build();
    }

    @Bean
    JwtDecoder demoJwtDecoder() {
        return token -> {
            if (!TOKEN.equals(token)) {
                throw new BadJwtException("Unknown demo bearer token");
            }
            return Jwt.withTokenValue(token).header("alg", "none").subject(ACTOR.toString()).build();
        };
    }
}
