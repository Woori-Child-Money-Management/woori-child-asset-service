package com.woori.childasset.global.config;

import java.time.Clock;
import java.util.Base64;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.woori.childasset.auth.JwtSessionDecoder;
import com.woori.childasset.global.error.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;

@Configuration
@ConditionalOnProperty(name = "auth.enabled", havingValue = "true")
class AuthLoginConfiguration {
    @Bean
    PasswordEncoder authPasswordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    SecretKey authSigningKey(@Value("${JWT_SECRET}") String encodedSecret) {
        byte[] key = Base64.getDecoder().decode(encodedSecret);
        if (key.length < 32) {
            throw new IllegalArgumentException("JWT_SECRET must decode to at least 32 bytes.");
        }
        return new SecretKeySpec(key, "HmacSHA256");
    }

    @Bean
    JwtEncoder authJwtEncoder(SecretKey authSigningKey) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(authSigningKey));
    }

    @Bean
    JwtDecoder authJwtDecoder(SecretKey authSigningKey, JdbcClient jdbc, Clock clock) {
        var nimbus = NimbusJwtDecoder.withSecretKey(authSigningKey).macAlgorithm(MacAlgorithm.HS256).build();
        // Session decoder checks claims using the same UTC clock as the token issuer.
        nimbus.setJwtValidator(jwt -> OAuth2TokenValidatorResult.success());
        return new JwtSessionDecoder(nimbus, jdbc, clock);
    }

    @Bean
    AuthenticationEntryPoint authBearerFailure() {
        return (request, response, failure) -> {
            if (failure instanceof AuthenticationServiceException) {
                SecurityConfig.write(request, response, ErrorCode.UPSTREAM_UNAVAILABLE);
                return;
            }
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            SecurityConfig.write(request, response, ErrorCode.UNAUTHENTICATED);
        };
    }

    @Bean
    CookieCsrfTokenRepository authCsrfTokens(
            @Value("${AUTH_COOKIE_SECURE:true}") boolean secure, Environment environment) {
        if (!secure && !environment.acceptsProfiles(Profiles.of("local"))) {
            throw new IllegalArgumentException("Insecure auth cookies are supported only in the local profile.");
        }
        var tokens = CookieCsrfTokenRepository.withHttpOnlyFalse();
        tokens.setCookiePath("/");
        tokens.setCookieCustomizer(cookie -> cookie.secure(secure).sameSite("Lax"));
        return tokens;
    }

    @Bean
    @Order(0)
    SecurityFilterChain authLoginEndpoints(HttpSecurity http, CookieCsrfTokenRepository csrfTokens)
            throws Exception {
        return http
                .securityMatcher("/api/v1/auth/csrf", "/api/v1/auth/login", "/api/v1/auth/refresh", "/api/v1/auth/logout")
                .csrf(csrf -> csrf.spa().csrfTokenRepository(csrfTokens))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/api/v1/auth/csrf").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/auth/refresh", "/api/v1/auth/logout")
                                .permitAll()
                        .anyRequest().denyAll())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, failure) ->
                                SecurityConfig.write(request, response, ErrorCode.UNAUTHENTICATED))
                        .accessDeniedHandler((request, response, failure) ->
                                SecurityConfig.write(request, response, ErrorCode.FORBIDDEN)))
                .build();
    }
}
