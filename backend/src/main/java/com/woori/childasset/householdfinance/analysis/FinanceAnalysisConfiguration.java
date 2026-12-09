package com.woori.childasset.householdfinance.analysis;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;

import com.woori.childasset.householdfinance.collection.CollectionAccess;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService;
import com.woori.childasset.householdfinance.collection.MockMyDataClient;

import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "household-finance.analysis.jdbc-enabled", havingValue = "true")
class FinanceAnalysisConfiguration {
    @Bean
    JdbcFinanceAnalysisDrafts jdbcFinanceAnalysisDrafts(JdbcClient jdbc, ObjectMapper json,
                                                        PlatformTransactionManager transactions, Clock clock) {
        return new JdbcFinanceAnalysisDrafts(jdbc, json, transactions, clock);
    }

    @Bean
    FinanceAnalysisService jdbcFinanceAnalysisService(FinanceAnalysisService.Access access, CollectionAccess grants,
            JdbcClient jdbc, ObjectMapper json, PlatformTransactionManager transactions, Clock clock, Environment environment,
            JdbcFinanceAnalysisDrafts drafts, org.springframework.beans.factory.ObjectProvider<LocalAnalysisPeriod> periods,
            MockMyDataClient mockClient) {
        var businessClock = clock.withZone(ZoneId.of("Asia/Seoul"));
        if (environment.acceptsProfiles(Profiles.of("local"))) {
            var demo = environment.getProperty("mock.analysis.instant", Instant.class);
            if (demo != null) {
                businessClock = Clock.fixed(demo, businessClock.getZone());
            }
        }
        var period = periods.getIfAvailable();
        if (period != null) businessClock = period.clock(businessClock);
        var collection = new FinanceCollectionService(grants, mockClient, businessClock);
        return new FinanceAnalysisService(collection::collect, access, drafts,
                new JdbcFinanceConfirmations(jdbc, json, transactions), clock);
    }
}
