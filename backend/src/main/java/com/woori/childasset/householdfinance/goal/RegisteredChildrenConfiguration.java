package com.woori.childasset.householdfinance.goal;

import java.time.LocalDate;
import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService;
import com.woori.childasset.householdfinance.goal.ChildRepository.ChildSummary;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "household-finance.children.jdbc-enabled", havingValue = "true")
class RegisteredChildrenConfiguration {
    @Bean
    ChildRepository registeredChildren(JdbcClient jdbc) {
        return family -> jdbc.sql("""
                SELECT id, display_name, birth_date
                FROM children
                WHERE family_id = :family
                ORDER BY created_at, id
                """).param("family", family.toString())
                .query((row, index) -> new ChildSummary(UUID.fromString(row.getString("id")),
                        row.getString("display_name"), row.getObject("birth_date", LocalDate.class))).list();
    }

    @Bean
    ChildService jdbcChildService(ChildService.ChildReadAccess access, FinanceAnalysisService finance,
                                 ChildRepository children) {
        return new ChildService(access, finance, children);
    }
}
