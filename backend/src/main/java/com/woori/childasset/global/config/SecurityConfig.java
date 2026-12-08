package com.woori.childasset.global.config;

import java.io.IOException;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

import com.woori.childasset.global.error.ErrorCode;
import com.woori.childasset.global.security.DemoGuardianHeaderFilter;
import com.woori.childasset.global.web.ErrorResponse;
import com.woori.childasset.global.web.TraceIdFilter;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisController;
import com.woori.childasset.householdfinance.dashboard.DashboardController;
import com.woori.childasset.householdfinance.goal.ChildController;
import com.woori.childasset.householdfinance.goal.InitialPlanController;
import com.woori.childasset.householdfinance.goal.InitialDraftRecommendationController;

import tools.jackson.databind.json.JsonMapper;

@Configuration
public class SecurityConfig {

    /** BE1 family and consent APIs (F03~F11). */
    static final String[] BE1_PATHS = {
            "/api/v1/families", "/api/v1/families/*", "/api/v1/families/*/invitations",
            "/api/v1/families/*/members/me", "/api/v1/family-invitations/accept",
            "/api/v1/family-invitations/received", "/api/v1/family-invitations/*/accept",
            "/api/v1/families/*/finance-consents", "/api/v1/families/*/finance-consents/me",
            "/api/v1/families/*/finance-consents/analysis-readiness",
            "/api/v1/families/*/finance-consents/*/revoke", "/api/v1/finance-connections/me",
            "/api/v1/finance-connections/institutions", "/api/v1/families/*/finance-connections/me/assets"
    };

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, Environment environment,
            ObjectProvider<JwtDecoder> decoders,
            @Qualifier("authBearerFailure") ObjectProvider<AuthenticationEntryPoint> bearerFailures) throws Exception {
        http
                // Authentication cookie routes have their own CSRF-protected chain.
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(HttpMethod.GET, "/api/health").permitAll()
                        .requestMatchers(HttpMethod.GET, FinanceAnalysisController.DRAFT_PATH,
                                FinanceAnalysisController.TRANSACTIONS_PATH,
                                FinanceAnalysisController.LATEST_CONFIRMED_PATH, ChildController.PATH).authenticated()
                        .requestMatchers(HttpMethod.POST, FinanceAnalysisController.PATH, "/api/v1/families/*/demo-finance-analyses",
                                FinanceAnalysisController.TRANSFER_RELEASE_PATH,
                                FinanceAnalysisController.CONFIRM_PATH, InitialPlanController.PATH, InitialPlanController.CONFIRM_PATH,
                                InitialDraftRecommendationController.RECOMMENDATIONS,
                                InitialDraftRecommendationController.SIMULATIONS).authenticated()
                        .requestMatchers(HttpMethod.GET, InitialPlanController.DRAFT_PATH,
                                InitialPlanController.ACTIVE_GOAL_PATH, DashboardController.PATH,
                                DashboardController.DETAIL_PATH, "/api/v1/products", "/api/v1/products/*").authenticated()
                        .requestMatchers(HttpMethod.PATCH, InitialPlanController.DRAFT_PATH).authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/v1/me", "/api/v1/me/investment-profile").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/v1/me/investment-profile",
                                "/api/v1/families/*/members/me/relationship").authenticated()
                        .requestMatchers(HttpMethod.DELETE, InitialPlanController.GOAL_PATH).authenticated()
                        .requestMatchers(BE1_PATHS).authenticated()
                        .anyRequest().denyAll())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, e) ->
                                write(request, response, ErrorCode.UNAUTHENTICATED))
                        .accessDeniedHandler((request, response, e) ->
                                write(request, response, ErrorCode.FORBIDDEN)));
        var bearerFailure = bearerFailures.getIfAvailable();
        if (bearerFailure != null) {
            http.oauth2ResourceServer(o -> o.jwt(j -> j.decoder(decoders.getObject()))
                    .authenticationEntryPoint(bearerFailure));
            http.exceptionHandling(errors -> errors.authenticationEntryPoint(bearerFailure));
        } else if (environment.acceptsProfiles(Profiles.of("local"))) {
            http.addFilterBefore(new DemoGuardianHeaderFilter(), AnonymousAuthenticationFilter.class);
        }
        return http.build();
    }

    static void write(HttpServletRequest request, HttpServletResponse response, ErrorCode code)
            throws IOException {
        response.setStatus(code.status().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        JSON.writeValue(response.getOutputStream(), new ErrorResponse(code.name(), code.defaultMessage(),
                Map.of(), TraceIdFilter.current(request)));
    }
}
