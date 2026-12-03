package com.woori.childasset.householdfinance.goal;

import java.time.Clock;
import java.time.ZoneId;
import java.util.Optional;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;

import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService;
import com.woori.childasset.householdfinance.goal.GoalStore.CurrentPlan;
import com.woori.childasset.portfolio.plan.persistence.PlanRepository;

import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "household-finance.goal.jdbc-enabled", havingValue = "true")
class JdbcGoalConfiguration {
    @Bean
    JdbcGoalStore jdbcGoalStore(JdbcClient jdbc, ObjectMapper json, PlatformTransactionManager transactions) {
        return new JdbcGoalStore(jdbc, json, transactions);
    }

    @Bean
    CommittedGoalPlans committedGoalPlans(PlanRepository plans) {
        return new CommittedGoalPlans(plans);
    }

    @Bean
    InitialPlanService jdbcInitialPlanService(InitialPlanService.Access access, FinanceAnalysisService finance,
                                               JdbcGoalStore store, CommittedGoalPlans plans, Clock clock) {
        return new InitialPlanService(access, finance, store,
                (family, goal) -> plans.find(family, goal)
                        .map(plan -> new CurrentPlan(plan.planId(), plan.revision(), plan.items().stream()
                                .map(item -> item.forecast().monthlyAmountKrw()).toList())),
                (family, composition) -> Optional.empty(), clock.withZone(ZoneId.of("Asia/Seoul")));
    }
}
