package com.woori.childasset.planreview;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import java.util.UUID;

@Configuration
class ReviewSecurity {
    @Bean
    @Order(1)
    SecurityFilterChain reviewEndpoints(HttpSecurity http, ObjectProvider<JwtDecoder> decoders,
            org.springframework.core.env.Environment environment,
            @Qualifier("authBearerFailure") ObjectProvider<AuthenticationEntryPoint> bearerFailures) throws Exception {
        var bearerError = new BearerTokenAuthenticationEntryPoint();
        AuthenticationEntryPoint unauthorized = (request, response, failure) -> {
            bearerError.commence(request, response, failure);
            if (request.getRequestURI().startsWith(request.getContextPath() + "/api/v1/me/notification-devices/")) {
                response.setStatus(HttpStatus.UNAUTHORIZED.value());
                response.setContentType("application/json");
                response.getWriter().printf("""
                        {"code":"UNAUTHENTICATED","message":"Authentication required","traceId":"%s"}
                        """, UUID.randomUUID());
            }
        };
        var bearerFailure = bearerFailures.getIfAvailable();
        var entryPoint = bearerFailure == null ? unauthorized : bearerFailure;
        http.securityMatcher(
                        "/review-events/**",
                        "/goals/*/plan-changes",
                        "/api/v1/me/notification-devices/**",
                        "/api/v1/review-events/**",
                        "/api/v1/goals/*/plan-changes")
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a.anyRequest().authenticated())
                .exceptionHandling(e -> e.authenticationEntryPoint(entryPoint));
        if (bearerFailure == null && environment.acceptsProfiles(org.springframework.core.env.Profiles.of("local"))) {
            http.addFilterBefore(new com.woori.childasset.global.security.DemoGuardianHeaderFilter(),
                    org.springframework.security.web.authentication.AnonymousAuthenticationFilter.class);
        }
        var decoder = decoders.getIfAvailable();
        if (decoder != null) http.oauth2ResourceServer(o -> o.jwt(j -> j.decoder(decoder)).authenticationEntryPoint(entryPoint));
        return http.build();
    }
}
