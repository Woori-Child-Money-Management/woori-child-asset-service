package com.woori.childasset.householdfinance.dashboard;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AnalysisFailure;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.FailureCode;
import com.woori.childasset.householdfinance.dashboard.Dashboard.Direction;
import com.woori.childasset.householdfinance.dashboard.Dashboard.ReviewEvent;
import com.woori.childasset.householdfinance.dashboard.DashboardQueryService.BaseForecast;
import com.woori.childasset.householdfinance.dashboard.DashboardQueryService.Portfolio;
import com.woori.childasset.householdfinance.dashboard.DashboardQueryService.Product;
import com.woori.childasset.householdfinance.goal.CommittedGoalPlans;
import com.woori.childasset.householdfinance.goal.JdbcGoalStore;
import com.woori.childasset.portfolio.recommendation.application.RecommendationResult.ForecastItem;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "household-finance.dashboard.jdbc-enabled", havingValue = "true")
class JdbcDashboardConfiguration {
    @Bean
    DashboardQueryService jdbcDashboard(DashboardQueryService.Access access, FinanceAnalysisService finance,
                                       JdbcGoalStore goals, CommittedGoalPlans plans, JdbcClient jdbc, Clock clock) {
        return new DashboardQueryService(access, finance, goals, (family, goal) -> plans.find(family, goal).map(plan -> {
            var items = plan.items().stream().map(item -> product(jdbc, item.forecast())).toList();
            long contribution = items.stream().map(Product::monthlyAmountKrw).reduce(0L, Math::addExact);
            if (contribution != plan.allocatedKrw()) {
                throw new DashboardFailure(DashboardFailure.Code.DATA_CONFLICT);
            }
            return new Portfolio(goal, plan.planId(), plan.revision(), items,
                    new BaseForecast(plan.targetAmountKrw(), plan.targetDate(), plan.expectedAmountKrw(), plan.shortfallKrw()));
        }), (actor, family) -> reviewEvent(jdbc, finance, actor, family), clock.withZone(ZoneId.of("Asia/Seoul")));
    }

    private Product product(JdbcClient jdbc, ForecastItem item) {
        if (item == null || item.productId() == null || item.assetClass() == null) {
            throw new DashboardFailure(DashboardFailure.Code.DATA_CONFLICT);
        }
        return jdbc.sql("SELECT name, provider_name, description, preferential_terms FROM products WHERE id = ?")
                .param(item.productId().toString())
                .query((row, index) -> new Product(item.productId(), row.getString("name"), item.assetClass().name(),
                        row.getString("provider_name"), item.monthlyAmountKrw(), item.paymentMonths(),
                        row.getString("description"), row.getString("preferential_terms")))
                .optional().orElseThrow(() -> new DashboardFailure(DashboardFailure.Code.DATA_CONFLICT));
    }

    private Optional<ReviewEvent> reviewEvent(JdbcClient jdbc, FinanceAnalysisService finance, UUID actor, UUID family) {
        return jdbc.sql("""
                SELECT e.id, e.direction, e.status, e.detected_month, e.baseline_analysis_id
                FROM review_events e
                JOIN finance_analyses a ON a.id = e.baseline_analysis_id AND a.family_id = e.family_id
                    AND a.scope_key = e.scope_key AND a.is_initial_baseline
                WHERE e.family_id = ? AND e.status = 'OPEN'
                ORDER BY e.detected_month DESC, e.created_at DESC, e.id DESC
                """).param(family.toString())
                .query((row, index) -> new EventRow(new ReviewEvent(UUID.fromString(row.getString("id")),
                        Direction.valueOf(row.getString("direction")), row.getString("status"),
                        YearMonth.from(row.getObject("detected_month", LocalDate.class))),
                        UUID.fromString(row.getString("baseline_analysis_id")))).list().stream()
                .filter(row -> canViewBaseline(finance, actor, family, row.baseline()))
                .map(EventRow::event).findFirst();
    }

    private boolean canViewBaseline(FinanceAnalysisService finance, UUID actor, UUID family, UUID analysis) {
        try {
            return finance.readConfirmed(actor, family, analysis).isPresent();
        } catch (AnalysisFailure error) {
            if (error.code() == FailureCode.NOT_FOUND) {
                return false;
            }
            throw error;
        }
    }

    private record EventRow(ReviewEvent event, UUID baseline) {}
}
