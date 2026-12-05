package com.woori.childasset.householdfinance.goal;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.beans.factory.ObjectProvider;
import com.woori.childasset.portfolio.plan.application.PlanConfirmationService;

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
    JdbcGoalStore jdbcGoalStore(JdbcClient jdbc, ObjectMapper json, PlatformTransactionManager transactions,
                               PlanConfirmationService confirmations, ObjectProvider<InitialDraftRecommendationContext> contexts) {
        return new JdbcGoalStore(jdbc, json, transactions, confirmations, contexts);
    }

    @Bean
    CommittedGoalPlans committedGoalPlans(PlanRepository plans) {
        return new CommittedGoalPlans(plans);
    }

    @Bean
    InitialPlanService jdbcInitialPlanService(InitialPlanService.Access access, FinanceAnalysisService finance,
                                               JdbcGoalStore store, CommittedGoalPlans plans, PlanRepository portfolio, Clock clock) {
        return new InitialPlanService(access, finance, store,
                (family, goal) -> plans.find(family, goal)
                        .map(plan -> new CurrentPlan(plan.planId(), plan.revision(), plan.items().stream()
                                .map(item -> item.forecast().monthlyAmountKrw()).toList())),
                (family, composition, id) -> portfolio.findSimulation(id)
                        .filter(simulation -> simulation.confirmable() && simulation.validUntil() != null
                                && clock.instant().isBefore(simulation.validUntil())
                                && family.equals(simulation.familyId()) && simulation.basePlanId() == null
                                && simulation.baseRevision() == null
                                && composition.confirmedAnalysisId().equals(simulation.analysisId())
                                && simulation.input() != null
                                && composition.id().equals(simulation.input().draftKey())
                                && java.util.Objects.equals(composition.version(), simulation.input().draftVersion()))
                        .map(simulation -> new GoalStore.Simulation(id, composition.version(), 0)),
                clock.withZone(ZoneId.of("Asia/Seoul")));
    }
}
