package com.woori.childasset.planreview;

import static com.woori.childasset.planreview.integration.ReviewPartners.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.woori.childasset.planreview.adjustment.ChatIntent;
import com.woori.childasset.planreview.adjustment.ChatIntent.Action;
import com.woori.childasset.planreview.adjustment.ChatIntent.Preference;
import com.woori.childasset.planreview.adjustment.ChatRules;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

class ReviewChatServiceTest {
    static final long CURRENT = 500_000;
    final UUID user = UUID.randomUUID(), event = UUID.randomUUID(), child = UUID.randomUUID();
    final Plan plan = new Plan(child, UUID.randomUUID(), UUID.randomUUID(), 1, LocalDate.of(2031, 12, 1),
            20_000_000, CURRENT, "v1");
    final Conditions conditions = new Conditions(List.of(
            new Item("S1", 300_000, 250_000, 50_000, true, "적금", "SAVINGS"),
            new Item("F1", 200_000, 100_000, 50_000, true, "채권펀드", "BOND_FUND")),
            12, new InitialProfile("BALANCED_RISK", "BALANCED", Map.of("SAVINGS", 75, "BOND_FUND", 25)));
    final Planning planning = mock(Planning.class);
    final ReviewWorkflow flow = mock(ReviewWorkflow.class);

    ReviewChatTools tools() {
        return tools("펀드는 그대로 두고 줄여줘");
    }

    ReviewChatTools tools(String message) {
        when(planning.compare(any(), anyMap())).thenAnswer(inv -> {
            Plan target = inv.getArgument(0);
            Map<String, Long> changes = inv.getArgument(1);
            long s = changes.getOrDefault("S1", 300_000L), f = changes.getOrDefault("F1", 200_000L);
            if (s + f != target.budgetKrw() || s < 250_000 || f < 100_000 || s % 50_000 != 0 || f % 50_000 != 0)
                return Optional.empty();
            return Optional.of(new Compared(UUID.randomUUID(), Map.of("S1", 300_000L, "F1", 200_000L),
                    Map.of("S1", s, "F1", f), new Projection(CURRENT, 3_200_000, 0),
                    new Projection(target.budgetKrw(), 2_500_000 + s + 2 * f, 0), 0));
        });
        return new ReviewChatTools(flow, user, event, child, plan, conditions, planning,
                Map.of("S1", "모의 적금", "F1", "모의 채권펀드"), "월 가용금액: 처음 기준 50만 원", message);
    }

    @Test
    void lookupComesFirstAndHappensOnce() {
        var tools = tools();
        assertThat(tools.calculateByProfileRatio(400_000)).contains("먼저 getPlanConditions");
        assertThat(tools.getPlanConditions()).contains("지금 월 납입 총액: 50만 원", "모의 적금 [예적금] 현재·최대 30만 원",
                "최소 25만 원, 5만 원 단위", "월 가용금액");
        assertThat(tools.getPlanConditions()).startsWith("이미 조회");
        verifyNoInteractions(flow);
    }

    @Test
    void amountOnlyUsesProfileRatioAndSavesTheServerResult() {
        var tools = tools();
        tools.getPlanConditions();
        assertThat(tools.calculateByProfileRatio(400_000)).startsWith("성공(최초 성향 비율대로)").contains("목표 부족액");
        verify(flow).saveCustomOption(eq(user), eq(event), eq(child), eq(400_000L), any(), contains("처음 정한 투자성향 비율"), any());
        assertThat(tools.savedBudget).isEqualTo(400_000L);
    }

    @Test
    void fixedFundFailureExplainsHowFarItCanGoThenSecondTrySucceeds() {
        var tools = tools();
        tools.getPlanConditions();
        assertThat(tools.calculateWithFixed(400_000, "FUND"))
                .startsWith("실패:").contains("월 45만 원까지만", "최대 5만 원 감액", "한 번 더");
        assertThat(tools.calculateWithFixed(450_000, "펀드")).startsWith("성공(펀드는 그대로 두고)");
        verify(flow).saveCustomOption(eq(user), eq(event), eq(child), eq(450_000L),
                argThat(c -> c.after().get("F1") == 200_000L && c.after().get("S1") == 250_000L),
                eq("펀드는 그대로 두고 나머지를 처음 정한 비율대로 나눴어요. 예적금에서 5만 원을 줄였어요. 펀드는 그대로예요."), any());
        assertThat(tools.calculateByProfileRatio(400_000)).contains("두 번까지");
        assertThat(tools.used).containsExactly("getPlanConditions", "calculateWithFixed", "calculateWithFixed",
                "calculateByProfileRatio");
    }

    @Test
    void unitAndRangeMistakesComeBackAsReasons() {
        var tools = tools();
        tools.getPlanConditions();
        assertThat(tools.calculateByProfileRatio(40)).contains("원 단위 정수", "260000");
        assertThat(tools.calculateByProfileRatio(600_000)).contains("50만 원보다 적은");
        assertThat(tools.calculateByProfileRatio(480_000)).contains("5만 원 단위", "월 45만 원");
        assertThat(tools.calculateWithFixed(450_000, "BOND")).contains("FUND, EQUITY_FUND, BOND_FUND, DEPOSIT");
    }

    @Test
    void rulesFallbackReplyAndKeep() {
        assertThat(ReviewChatService.compose(new ChatIntent(Action.REDUCE, 300_000L, null, Preference.RETURN_SUPPORT, null),
                CURRENT, "RULES").reply()).isEqualTo("월 50만 원에서 30만 원으로 줄여 볼게요. 펀드는 그대로 둘게요.");
        assertThat(ReviewChatService.compose(new ChatIntent(Action.REDUCE, 600_000L, null, null, null), CURRENT, "RULES")
                .monthlyBudgetKrw()).isNull();
        assertThat(ReviewChatService.compose(new ChatIntent(Action.KEEP, null, null, null, null), CURRENT, "RULES")
                .action()).isEqualTo("KEEP");
    }

    @Test
    void progressTalkIsNeverShownToTheGuardian() {
        assertThat(ReviewChatService.withoutProgressTalk("지금 계획을 유지할까요? 계산을 시작했어요. 잠시 기다려 주세요."))
                .isEqualTo("지금 계획을 유지할까요?");
        assertThat(ReviewChatService.withoutProgressTalk("가용금액이 줄었어요. 서버가 검증해요.")).isEqualTo("가용금액이 줄었어요.");
        assertThat(ReviewChatService.withoutProgressTalk("월 30만 원이에요. 이 금액으로 분배할 수 있는지 계산 시작하나요?"))
                .isEqualTo("월 30만 원이에요.");
    }

    @Test
    void whyTheAlertCameIsAnsweredFromTheRealTrend() {
        assertThat(ChatRules.asksWhyAlert("왜 이런 알림이 왔어?")).isTrue();
        assertThat(ChatRules.asksWhyAlert("이 안내는 무슨 뜻이야")).isTrue();
        assertThat(ChatRules.asksWhyAlert("월 35만 원으로 줄여줘")).isFalse();
        assertThat(ChatRules.asksWhyAlert("왜 펀드만 줄었어?")).isFalse();
        var trend = new ReviewStore.AvailabilityTrend(500_000, List.of(
                new ReviewStore.MonthlyAvailability(java.time.YearMonth.of(2026, 12), 450_000),
                new ReviewStore.MonthlyAvailability(java.time.YearMonth.of(2027, 1), 380_100),
                new ReviewStore.MonthlyAvailability(java.time.YearMonth.of(2027, 2), 357_100)));
        assertThat(ReviewChatService.alertReason(trend, 400_000)).isEqualTo(
                "월 가용금액이 처음 기준 50만 원에서 12월 45만 원, 1월 380,100원, 2월 357,100원으로 3개월 연속 줄었어요."
                        + " 지금 매달 넣는 40만 원보다 적어져서, 납입액을 다시 볼 수 있게 안내를 드렸어요.");
    }

    @Test
    void keepingOnlyTheStockFundIsUnderstood() {
        var intent = ChatRules.interpret("주식펀드 빼고 20만원으로 줄이면?", 400_000);
        assertThat(intent.action()).isEqualTo(Action.REDUCE);
        assertThat(intent.targetBudget(400_000)).isEqualTo(200_000L);
        assertThat(ChatRules.fixedGroup("주식펀드 빼고 20만원으로 줄이면?")).isEqualTo("EQUITY_FUND");
        assertThat(ChatRules.fixedGroup("채권펀드는 그대로 두고 5만원 줄여줘")).isEqualTo("BOND_FUND");
        assertThat(ChatRules.fixedGroup("펀드는 그대로 두고 5만원 줄여줘")).isEqualTo("FUND");
        assertThat(ChatRules.fixedGroup("월 25만원으로 줄여줘")).isNull();
        assertThat(ChatRules.mentionsGroup("주식펀드 빼고 20만원으로", "EQUITY_FUND")).isTrue();
        assertThat(ChatRules.mentionsGroup("월 25만원으로 줄여줘", "EQUITY_FUND")).isFalse();
        assertThat(ChatRules.interpret("3만원 빼줘", 400_000).targetBudget(400_000)).isEqualTo(370_000L);
        assertThat(com.woori.childasset.planreview.adjustment.ReductionStrategies.assetClassesOf("EQUITY_FUND"))
                .containsExactly("EQUITY_FUND");
        assertThat(ReviewChatTools.groupName(java.util.Set.of("EQUITY_FUND"))).isEqualTo("주식형 펀드");
        assertThat(com.woori.childasset.planreview.adjustment.ReductionStrategies.assetClassesOf("EQUITY_FUND,BOND_FUND"))
                .containsExactlyInAnyOrder("EQUITY_FUND", "BOND_FUND");
        assertThat(com.woori.childasset.planreview.adjustment.ReductionStrategies.assetClassesOf("EQUITY_FUND, BOND")).isEmpty();
        assertThat(ReviewChatTools.groupName(java.util.Set.of("EQUITY_FUND", "BOND_FUND"))).isEqualTo("펀드");
    }

    @Test
    void shortMemoryKeepsRecentTurnsAndEarlierConditions() {
        var history = new ArrayList<ReviewChatService.Turn>();
        for (int i = 1; i <= 8; i++) history.add(new ReviewChatService.Turn(i % 2 == 1 ? "user" : "agent", "말 " + i));
        history.add(new ReviewChatService.Turn("system", "무시"));
        var recent = ReviewChatService.recent(history);
        assertThat(recent).hasSize(6);
        assertThat(recent.get(0).text()).isEqualTo("말 3");
        assertThat(ReviewChatService.conversation(List.of())).isEmpty();
        assertThat(ReviewChatService.conversation(List.of(new ReviewChatService.Turn("user", "주식펀드 빼고 20만원으로"),
                new ReviewChatService.Turn("agent", "주식형 펀드는 그대로 두고 나눴어요."))))
                .contains("이전 대화", "보호자: 주식펀드 빼고 20만원으로", "상담: 주식형 펀드는 그대로 두고 나눴어요.");
        String said = ReviewChatService.userSaid("그래", List.of(new ReviewChatService.Turn("user", "주식펀드 빼고 20만원으로"),
                new ReviewChatService.Turn("agent", "채권형 펀드도 줄일까요?")));
        assertThat(ChatRules.mentionsGroup(said, "EQUITY_FUND")).isTrue();
        assertThat(said).doesNotContain("채권형 펀드도 줄일까요");
        assertThat(ReviewChatService.recent(null)).isEmpty();
        assertThat(ChatRules.agrees("그래")).isTrue();
        assertThat(ChatRules.agrees("응 그렇게 해줘")).isFalse();
        assertThat(ChatRules.agrees("그렇게 해줘")).isTrue();
        assertThat(ChatRules.agrees("그래도 20만원은 너무 적어")).isFalse();
        assertThat(ReviewChatService.suggestedBudget(List.of(new ReviewChatService.Turn("user", "20만원?"),
                new ReviewChatService.Turn("agent", "펀드는 그대로 두고 줄이면 상품별 최소 납입액 때문에 월 211,000원까지만 줄일 수 있어요(최대 189,000원 감액). 어떻게 할까요?"))))
                .isEqualTo(211_000L);
        assertThat(ReviewChatService.suggestedBudget(List.of(new ReviewChatService.Turn("agent", "얼마로 줄일까요?")))).isNull();
        assertThat(ReviewChatService.historyBudget(List.of(new ReviewChatService.Turn("user", "주식펀드 빼고 20만원으로 줄이면?"),
                new ReviewChatService.Turn("agent", "주식형 펀드는 그대로 두고 나눴어요. (만든 맞춤안: 월 200,000원)")))).isEqualTo(200_000L);
        assertThat(ReviewChatService.historyBudget(List.of(new ReviewChatService.Turn("user", "25만원으로 해줘")))).isEqualTo(250_000L);
        assertThat(ReviewChatService.historyBudget(List.of())).isNull();
        assertThat(ReviewChatService.withoutDoneClaims("채권 펀드와 주식 펀드는 그대로 두고 20만 원으로 줄인 맞춤형 계획을 만들겠습니다.")).isEmpty();
        assertThat(ChatRules.fixedGroup("주식펀드 빼고 20만원으로\n채권펀드랑 주식펀드만 유지하면?\n그래")).isEqualTo("FUND");
        assertThat(ReviewChatService.withoutProgressTalk("두 펀드를 유지할게요. 지금부터 다시 계산해 볼게요."))
                .isEqualTo("두 펀드를 유지할게요.");
        assertThat(ReviewChatService.withoutDoneClaims("네, 두 펀드를 그대로 두고 월납입액을 줄였어요. 어떻게 할까요?"))
                .isEqualTo("어떻게 할까요?");
        assertThat(ReviewChatService.withoutProgressTalk("채권형 펀드도 그대로 둘게요. (만든 맞춤안: 월 200,000원)"))
                .isEqualTo("채권형 펀드도 그대로 둘게요.");
    }

    @Test
    void keepingThePlanOnlyPointsToTheButton() {
        assertThat(ChatRules.interpret("그냥 지금대로 할래", CURRENT).action()).isEqualTo(Action.KEEP);
        assertThat(ChatRules.interpret("이대로 둘래요", CURRENT).action()).isEqualTo(Action.KEEP);
        assertThat(ChatRules.interpret("펀드는 그대로 두고 3만원 줄여줘", CURRENT).action()).isEqualTo(Action.REDUCE);
        assertThat(ReviewChatService.compose(ChatRules.interpret("그냥 지금대로 할래", CURRENT), CURRENT, "RULES").reply())
                .contains("네, 유지할게요");
    }

    @Test
    void inventedFixedConditionIsRejectedWithoutUsingACalculation() {
        var tools = tools("월 45만원으로 줄여줘");
        tools.getPlanConditions();
        assertThat(tools.calculateWithFixed(450_000, "FUND")).startsWith("실패:").contains("calculateByProfileRatio");
        assertThat(tools.calculations).isZero();
        verifyNoInteractions(flow);
        assertThat(ChatRules.mentionsGroup("적금은 깨지 말고", "DEPOSIT")).isTrue();
        assertThat(ChatRules.mentionsGroup("월 25만원으로", "FUND")).isFalse();
    }

    @Test
    void numbersNotInToolResultsAreDropped() {
        var sources = List.of("성공: 월 29만 원 → 26만 원. 예적금에서 3만 원을 줄였어요. 목표일 예상액 14,837,107원 → 13,779,134원");
        assertThat(ReviewChatService.amounts("약 1,483만 7,107원에서 26만 원, 72,500원")).containsExactly(14_837_107L, 260_000L, 72_500L);
        assertThat(ReviewChatService.grounded(
                "펀드를 그대로 두고 월 26만 원으로 조정했어요. 예상액은 약 5,163만원에서 6,221만원이 변합니다.", sources))
                .isEqualTo("펀드를 그대로 두고 월 26만 원으로 조정했어요.");
        assertThat(ReviewChatService.grounded("예상액은 1,483만 7,107원에서 1,377만 9,134원으로 줄어요.", sources))
                .isEqualTo("예상액은 1,483만 7,107원에서 1,377만 9,134원으로 줄어요.");
        assertThat(ReviewChatService.grounded("목표일까지 3개월 남았어요.", sources)).isEqualTo("목표일까지 3개월 남았어요.");
    }
}
