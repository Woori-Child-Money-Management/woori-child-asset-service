package com.woori.localbackend;

import com.woori.childasset.ChildAssetServiceApplication;
import com.woori.childasset.portfolio.adjustment.api.PortfolioAdjustmentController;
import com.woori.childasset.portfolio.recommendation.application.RecommendationSource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

/** Loopback-only HTTP verification for the single F08 seed account. */
@TestConfiguration(proxyBeanMethods = false)
public class LocalRecommendationApplication {
    private static final String A03 = "/api/v1/goals/{goalId}/recommendations";
    private static final String A04 = "/api/v1/recommendations/{runId}";
    private static final String A05 = "/api/v1" + PortfolioAdjustmentController.PATH;

    public static void main(String[] args) {
        var port = System.getenv().getOrDefault("F08_DEMO_PORT", "8080");
        SpringApplication.from(ChildAssetServiceApplication::main).with(LocalRecommendationApplication.class)
                .run("--server.address=127.0.0.1", "--server.port=" + port, "--spring.profiles.active=local",
                        "--DB_HOST=127.0.0.1");
    }

    @Bean
    RecommendationSource localRecommendationSource(JdbcTemplate jdbc) {
        return new LocalRecommendationSource(jdbc);
    }

    @Bean
    @Order(0)
    SecurityFilterChain localRecommendationSecurity(HttpSecurity http) throws Exception {
        return http.securityMatcher(A03, A04, A05)
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.requestMatchers(HttpMethod.POST, A03, A05).authenticated()
                        .requestMatchers(HttpMethod.GET, A04).authenticated().anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth.jwt(Customizer.withDefaults()))
                .build();
    }

    @Bean
    JwtDecoder localRecommendationToken(@Value("${f08.demo.token:}") String expected) {
        if (expected.length() < 32 || !expected.matches("[A-Za-z0-9._~-]+")) {
            throw new IllegalArgumentException("Set F08_DEMO_TOKEN to a random bearer token of at least 32 characters");
        }
        byte[] expectedBytes = expected.getBytes(StandardCharsets.UTF_8);
        return token -> {
            if (!MessageDigest.isEqual(expectedBytes, token.getBytes(StandardCharsets.UTF_8))) {
                throw new BadJwtException("Invalid local recommendation token");
            }
            return Jwt.withTokenValue(token).header("alg", "none")
                    .subject(LocalRecommendationSource.ACTOR.toString()).build();
        };
    }
}
