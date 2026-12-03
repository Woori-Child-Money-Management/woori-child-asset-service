package com.woori.localbackend;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

import com.woori.childasset.ChildAssetServiceApplication;
import com.woori.childasset.global.security.DemoGuardianHeaderFilter;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisController;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService;
import com.woori.childasset.householdfinance.collection.CollectionAccess;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService;
import com.woori.childasset.householdfinance.collection.MockMyDataClient;
import com.woori.childasset.householdfinance.goal.ChildController;
import com.woori.childasset.householdfinance.goal.ChildService;
import com.woori.childasset.householdfinance.goal.InitialPlanController;
import com.woori.childasset.householdfinance.goal.InitialPlanService;

@TestConfiguration(proxyBeanMethods = false)
public class LocalFamilyFinanceApplication {
    public static void main(String[] args) {
        String port = System.getenv().getOrDefault("LOCAL_FAMILY_FINANCE_PORT", "8080");
        SpringApplication.from(ChildAssetServiceApplication::main).with(LocalFamilyFinanceApplication.class)
                .run("--server.address=127.0.0.1", "--server.port=" + port, "--spring.profiles.active=local",
                        "--household-finance.analysis.enabled=true", "--household-finance.goal.enabled=true");
    }

    @Bean
    FinanceAnalysisService financeAnalysisService(FinanceAnalysisService.Access access, CollectionAccess collectionAccess,
            @Value("${mock.mydata.base-url:http://127.0.0.1:8081}") URI mockServer,
            @Value("${mock.analysis.instant:2026-04-01T01:00:00Z}") Instant demoInstant) {
        // The mock SQL contains completed months through March 2026. Keep expiry on the real clock.
        Clock collectionClock = Clock.fixed(demoInstant, ZoneId.of("Asia/Seoul"));
        var collector = new FinanceCollectionService(collectionAccess, new MockMyDataClient(mockServer), collectionClock);
        Clock wallClock = Clock.systemUTC();
        return new FinanceAnalysisService(collector::collect, access, LocalBackendApplication.inMemoryDrafts(wallClock),
                new InMemoryConfirmations(), wallClock);
    }

    @Bean
    InMemoryGoals localFamilyFinanceGoals() {
        return new InMemoryGoals();
    }

    @Bean
    ChildService childService(ChildService.ChildReadAccess access, FinanceAnalysisService finance, InMemoryGoals goals) {
        return new ChildService(access, finance, goals);
    }

    @Bean
    InitialPlanService initialPlanService(InitialPlanService.Access access, FinanceAnalysisService finance,
            InMemoryGoals goals) {
        return new InitialPlanService(access, finance, goals, goals, (family, draft) -> Optional.empty(),
                Clock.system(ZoneId.of("Asia/Seoul")));
    }

    @Bean
    @Order(0)
    SecurityFilterChain localFamilyFinanceSecurity(HttpSecurity http) throws Exception {
        return http.securityMatcher(FinanceAnalysisController.PATH, FinanceAnalysisController.DRAFT_PATH,
                        FinanceAnalysisController.CONFIRM_PATH, FinanceAnalysisController.LATEST_CONFIRMED_PATH,
                        ChildController.PATH, InitialPlanController.PATH, InitialPlanController.DRAFT_PATH)
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new DemoGuardianHeaderFilter(), AnonymousAuthenticationFilter.class)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, FinanceAnalysisController.DRAFT_PATH,
                                FinanceAnalysisController.LATEST_CONFIRMED_PATH, ChildController.PATH,
                                InitialPlanController.DRAFT_PATH).authenticated()
                        .requestMatchers(HttpMethod.POST, FinanceAnalysisController.PATH,
                                FinanceAnalysisController.CONFIRM_PATH, InitialPlanController.PATH).authenticated()
                        .requestMatchers(HttpMethod.PATCH, InitialPlanController.DRAFT_PATH).authenticated()
                        .anyRequest().denyAll())
                .build();
    }
}
