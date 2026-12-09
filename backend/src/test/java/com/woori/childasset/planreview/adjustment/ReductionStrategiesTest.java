package com.woori.childasset.planreview.adjustment;

import static com.woori.childasset.planreview.integration.ReviewPartners.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;

import java.time.LocalDate;
import java.util.*;

class ReductionStrategiesTest {
    final UUID review = UUID.randomUUID();
    final Plan plan = new Plan(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 1,
            LocalDate.of(2027, 1, 1), 3_000_000, 400_000, "v1");
    final Planning partner = mock(Planning.class);

    Conditions conditions(String investorType, Map<String, Integer> weights) {
        return new Conditions(List.of(
                new Item("S1", 300_000, 250_000, 50_000, true, "적금", "SAVINGS"),
                new Item("F1", 200_000, 100_000, 50_000, true, "채권펀드", "BOND_FUND")),
                12, new InitialProfile(investorType, "BALANCED", weights));
    }

    void partnerAcceptsValidAllocations() {
        when(partner.compare(eq(plan), anyMap())).thenAnswer(inv -> {
            Map<String, Long> changes = inv.getArgument(1);
            long s = changes.getOrDefault("S1", 300_000L), f = changes.getOrDefault("F1", 200_000L);
            if (s + f != 400_000 || s < 250_000 || f < 100_000 || s % 50_000 != 0 || f % 50_000 != 0)
                return Optional.empty();
            long expected = 2_500_000 + s + 2 * f;
            return Optional.of(new Compared(UUID.randomUUID(), Map.of("S1", 300_000L, "F1", 200_000L),
                    Map.of("S1", s, "F1", f), new Projection(500_000, 3_200_000, 0),
                    new Projection(400_000, expected, Math.max(0, 3_000_000 - expected)), 0));
        });
    }

    @Test
    void calculatesKeepRatioAndReturnSupportAsDifferentAllocations() {
        partnerAcceptsValidAllocations();
        var c = conditions("BALANCED_RISK", Map.of("SAVINGS", 75, "BOND_FUND", 25));

        var options = ReductionStrategies.calculate(plan, c, partner);

        assertThat(options).extracting(ReductionStrategies.Option::strategy)
                .containsExactly(ReductionStrategies.Strategy.KEEP_RATIO, ReductionStrategies.Strategy.RETURN_SUPPORT);
        assertThat(options.get(0).comparison().after()).containsEntry("S1", 300_000L).containsEntry("F1", 100_000L);
        assertThat(options.get(1).comparison().after()).containsEntry("S1", 250_000L).containsEntry("F1", 150_000L);
    }

    @Test
    void conservativeProfileWithoutFundsGetsOnlyKeepRatio() {
        partnerAcceptsValidAllocations();
        var c = conditions("CONSERVATIVE", Map.of("SAVINGS", 100));

        assertThat(ReductionStrategies.calculate(plan, c, partner))
                .extracting(ReductionStrategies.Option::strategy)
                .containsExactly(ReductionStrategies.Strategy.KEEP_RATIO);
    }

    @Test
    void defaultOrderFollowsInvestorTypeWhenModelIsUnavailable() {
        partnerAcceptsValidAllocations();
        when(partner.conditions(plan)).thenReturn(conditions("GROWTH", Map.of("SAVINGS", 75, "BOND_FUND", 25)));
        ObjectProvider<ChatModel> none = mock();
        when(none.getIfAvailable()).thenReturn(null);

        var result = new SavingsReviewAgent(none).prepare(review, plan, partner);

        assertThat(result).hasSize(2);
        assertThat(result.get(0).evidence().comparisonNumber()).isEqualTo(2);
        assertThat(result.get(0).explanation()).contains("투자성향을 기준으로");
        assertThat(result.get(1).explanation()).startsWith("비교용 비율 유지안");
    }

    @Test
    void modelRecommendationIsShownFirstWithoutNumbers() {
        partnerAcceptsValidAllocations();
        when(partner.conditions(plan)).thenReturn(conditions("BALANCED_RISK", Map.of("SAVINGS", 75, "BOND_FUND", 25)));
        ObjectProvider<ChatModel> models = mock();
        var agent = new SavingsReviewAgent(models) {
            @Override
            Choice recommend(UUID id, Plan p, Conditions c, List<ReductionStrategies.Option> options) {
                return new Choice(ReductionStrategies.Strategy.RETURN_SUPPORT,
                        "목표일까지 시간이 충분해 펀드를 유지할 만해요. 부족액이 30만 원 줄어요.");
            }
        };

        var result = agent.prepare(review, plan, partner);

        assertThat(result.get(0).evidence().comparisonNumber()).isEqualTo(2);
        assertThat(result.get(0).explanation()).startsWith("수익 보완안을 추천해요.")
                .contains("펀드를 유지할 만해요").doesNotContain("30만");
        assertThat(result.get(1).evidence().comparisonNumber()).isEqualTo(1);
    }

    @Test
    void summaryGivesModelServerCalculatedFigures() {
        partnerAcceptsValidAllocations();
        var c = conditions("AGGRESSIVE", Map.of("SAVINGS", 75, "BOND_FUND", 25));
        var options = ReductionStrategies.calculate(plan, c, partner);

        assertThat(SavingsReviewAgent.summary(plan, c, options))
                .contains("공격투자형", "남은 납입: 12개월", "1번 비율 유지안", "2번 수익 보완안", "목표 부족액");
    }

    @Test
    void recommendationToolAcceptsOnlyOfferedStrategies() {
        var tool = new SavingsReviewAgent.StrategyRecommendationTool(List.of(ReductionStrategies.Strategy.KEEP_RATIO));
        assertThatThrownBy(() -> tool.recommendStrategy(2, "x")).isInstanceOf(IllegalArgumentException.class);
        tool.recommendStrategy(1, "이유");
        assertThat(tool.chosen()).isEqualTo(ReductionStrategies.Strategy.KEEP_RATIO);
    }

    @Test
    void customCompareCanFixFundsAndSplitTheRestByProfileRatio() {
        partnerAcceptsValidAllocations();
        var c = conditions("BALANCED_RISK", Map.of("SAVINGS", 75, "BOND_FUND", 25));

        assertThat(ReductionStrategies.byProfileRatio(plan, c, partner)).get()
                .satisfies(o -> assertThat(o.comparison().after()).containsEntry("S1", 300_000L).containsEntry("F1", 100_000L));
        // 펀드 고정: 400,000원이면 적금이 최소액(250,000원) 아래로 내려가야 해서 불가능
        assertThat(ReductionStrategies.withFixed(plan, c, partner, ReductionStrategies.assetClassesOf("FUND"))).isEmpty();
        // 예적금 고정: 펀드만 줄여 400,000원을 맞춘다
        assertThat(ReductionStrategies.withFixed(plan, c, partner, ReductionStrategies.assetClassesOf("DEPOSIT"))).get()
                .satisfies(o -> assertThat(o.comparison().after()).containsEntry("S1", 300_000L).containsEntry("F1", 100_000L));
        assertThat(ReductionStrategies.assetClassesOf("펀드")).contains("BOND_FUND", "EQUITY_FUND");
        assertThat(ReductionStrategies.assetClassesOf("무엇")).isEmpty();
    }
}
