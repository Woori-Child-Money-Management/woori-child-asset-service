package com.woori.childasset;

import static com.woori.childasset.planreview.integration.ReviewPartners.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.woori.childasset.planreview.adjustment.SavingsReviewAgent;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.util.*;

class SavingsReviewAgentTest {
    final UUID review = UUID.randomUUID();
    final Plan plan =
            new Plan(
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    1,
                    LocalDate.of(2027, 1, 1),
                    3000000,
                    400000,
                    "v1");
    final Planning partner = mock(Planning.class);

    void givenBalance(long balance) {
        when(partner.conditions(plan))
                .thenReturn(
                        new Conditions(
                                List.of(
                                        new Item("S1", 300000, 250000, 50000, false, "목표일 이후 만기", "SAVINGS"),
                                        new Item(
                                                "F1", 200000, 100000, 50000, true, "목표일 전에 환매 가능", "BOND_FUND")),
                                2, new InitialProfile("BALANCED_RISK", "BALANCED",
                                        Map.of("SAVINGS", 75, "BOND_FUND", 25))));
        when(partner.compare(eq(plan), anyMap()))
                .thenAnswer(
                        inv -> {
                            Map<String, Long> changes = inv.getArgument(1);
                            long s = changes.getOrDefault("S1", 300000L),
                                    f = changes.getOrDefault("F1", 200000L);
                            if (s + f != 400000
                                    || s < 250000
                                    || s > 300000
                                    || f < 100000
                                    || f > 200000
                                    || s % 50000 != 0
                                    || f % 50000 != 0) return Optional.empty();
                            long expected = balance + 2 * f;
                            return Optional.of(
                                    new Compared(
                                            UUID.randomUUID(),
                                            Map.of("S1", 300000L, "F1", 200000L),
                                            Map.of("S1", s, "F1", f),
                                            new Projection(500000, balance + 400000, 0),
                                            new Projection(
                                                    400000,
                                                    expected,
                                                    Math.max(0, 3000000 - expected)),
                                            0));
                        });
    }

    @Test
    void bothToolsUseTheExactRequestedWonAmount() {
        var requestedPlan = plan.withBudget(449999);
        when(partner.conditions(requestedPlan)).thenReturn(new Conditions(
                List.of(new Item("F1", 500000, 0, 1, true, "원 단위 납입", "BOND_FUND")),
                2, new InitialProfile("BALANCED_RISK", "BALANCED", Map.of("BOND_FUND", 100))));
        var amounts = Map.of("F1", 449999L);
        var result = new Compared(UUID.randomUUID(), Map.of("F1", 500000L), amounts,
                new Projection(500000, 3100000, 0), new Projection(449999, 3000000, 0), 0);
        when(partner.compare(requestedPlan, amounts)).thenReturn(Optional.of(result));
        var tools = new SavingsReviewAgent.SavingsReviewTools(review, requestedPlan, partner);
        assertThat(tools.lookupCurrent()).containsEntry("budgetKrw", 449999L);
        assertThat(tools.compareSavingsOptions(review, amounts, "희망 총액과 일치")).contains(result);
    }

    @Test
    void firstToolComparisonPreservesInsuranceAndUsesClosestFeasibleMix() {
        var requestedPlan = plan.withBudget(300000);
        var current = Map.of("insurance", 50000L, "savings", 280000L, "fund", 170000L);
        when(partner.conditions(requestedPlan)).thenReturn(new Conditions(List.of(
                new Item("insurance", 50000, 0, 1000, true, "보험", "INSURANCE"),
                new Item("savings", 280000, 169000, 2000, true, "적금", "SAVINGS"),
                new Item("fund", 170000, 10000, 1000, true, "펀드", "BOND_FUND")),
                2, new InitialProfile("BALANCED_RISK", "BALANCED",
                        Map.of("SAVINGS", 54, "BOND_FUND", 36, "INSURANCE", 10))));
        var requested = Map.of("savings", 170000L, "fund", 80000L);
        var after = Map.of("insurance", 50000L, "savings", 170000L, "fund", 80000L);
        var result = new Compared(UUID.randomUUID(), current, after,
                new Projection(500000, 3000000, 0), new Projection(300000, 2800000, 200000), 0);
        when(partner.compare(requestedPlan, requested)).thenReturn(Optional.of(result));

        var tools = new SavingsReviewAgent.SavingsReviewTools(review, requestedPlan, partner);
        tools.lookupCurrent();
        assertThat(tools.previewCurrent(2, "다른 후보")).isEqualTo(result);
        verify(partner, times(1)).compare(requestedPlan, requested);
    }

    @Test
    void serverUsesNextClosestPlanWhenPartnerRejectsFirst() {
        givenBalance(2720000);
        when(partner.compare(plan, Map.of("F1", 100000L))).thenReturn(Optional.empty());
        var tools = new SavingsReviewAgent.SavingsReviewTools(review, plan, partner);
        tools.lookupCurrent();

        assertThat(tools.previewCurrent(1, "최초 비율 비교")).isInstanceOfSatisfying(
                Compared.class, option -> assertThat(option.after())
                        .containsEntry("S1", 250000L).containsEntry("F1", 150000L));
        var order = inOrder(partner);
        order.verify(partner).compare(plan, Map.of("F1", 100000L));
        order.verify(partner).compare(plan, Map.of("S1", 250000L, "F1", 150000L));
    }

    @Test
    void returnsNoOptionWhenExactBudgetCannotMatchProductSteps() {
        var requested = plan.withBudget(18);
        when(partner.conditions(requested)).thenReturn(new Conditions(List.of(
                new Item("savings", 10, 6, 4, true, "적금", "SAVINGS"),
                new Item("fund", 10, 4, 6, true, "펀드", "BOND_FUND")),
                2, new InitialProfile("BALANCED_RISK", "BALANCED",
                        Map.of("SAVINGS", 50, "BOND_FUND", 50))));
        var tools = new SavingsReviewAgent.SavingsReviewTools(review, requested, partner);
        tools.lookupCurrent();
        assertThat(tools.previewCurrent(1, "최초 비율 비교")).isEqualTo(Map.of("valid", false));
        verify(partner, never()).compare(any(), anyMap());
    }

    @ParameterizedTest
    @ValueSource(longs = {2700000, 2720000})
    void twoValidComparisonsAreCalculatedByPartner(long balance) {
        givenBalance(balance);
        var tools = new SavingsReviewAgent.SavingsReviewTools(review, plan, partner);
        tools.findSavingsOptions(review, "DECREASE_EXISTING");
        var first =
                tools.compareSavingsOptions(review, Map.of("F1", 100000L), "변경 상품 수 최소화")
                        .orElseThrow();
        assertThat(first.proposed().expectedKrw()).isEqualTo(balance + 200000);
        assertThat(first.proposed().shortfallKrw()).isPositive();
        var second =
                tools.compareSavingsOptions(
                                review, Map.of("S1", 250000L, "F1", 150000L), "목표일 전 사용 가능액 증가")
                        .orElseThrow();
        assertThat(second.proposed().expectedKrw()).isEqualTo(balance + 300000);
        assertThat(second.proposed().shortfallKrw()).isZero();
        assertThatThrownBy(() -> tools.compareSavingsOptions(review, Map.of(), "again"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void lookupRequiredAndFirstSuccessfulGoalStopsEarly() {
        givenBalance(2800000);
        var tools = new SavingsReviewAgent.SavingsReviewTools(review, plan, partner);
        assertThatThrownBy(() -> tools.compareSavingsOptions(review, Map.of(), "early"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> tools.findSavingsOptions(UUID.randomUUID(), "DECREASE_EXISTING"))
                .isInstanceOf(IllegalArgumentException.class);
        tools.findSavingsOptions(review, "DECREASE_EXISTING");
        tools.compareSavingsOptions(review, Map.of("F1", 100000L), "첫 안");
        assertThatThrownBy(() -> tools.compareSavingsOptions(review, Map.of("S1", 250000L), "late"))
                .isInstanceOf(IllegalStateException.class);
        verify(partner, times(1)).compare(any(), anyMap());
    }
}
