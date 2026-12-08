package com.woori.childasset.planreview.adjustment;

import static org.assertj.core.api.Assertions.assertThat;

import com.woori.childasset.planreview.adjustment.ChatIntent.Action;
import com.woori.childasset.planreview.adjustment.ChatIntent.Preference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;

import static org.mockito.Mockito.*;

class ChatRulesTest {
    static final long CURRENT = 500_000;

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "월 30만 원으로 줄여줘|300000",
            "펀드는 그대로 두고 35만 5천원으로|355000",
            "300,000원만 넣을래|300000",
            "비율대로 40만원|400000"})
    void readsTargetBudget(String message, long expected) {
        var intent = ChatRules.interpret(message, CURRENT);
        assertThat(intent.action()).isEqualTo(Action.REDUCE);
        assertThat(intent.targetBudget(CURRENT)).isEqualTo(expected);
    }

    @Test
    void readsReductionAmount() {
        assertThat(ChatRules.interpret("5만원 줄여줘", CURRENT).targetBudget(CURRENT)).isEqualTo(450_000);
        assertThat(ChatRules.interpret("3만원씩 덜 넣고 싶어", CURRENT).targetBudget(CURRENT)).isEqualTo(470_000);
    }

    @Test
    void readsPreferenceKeepAndQuestion() {
        assertThat(ChatRules.interpret("펀드는 그대로 두고 35만원으로", CURRENT).preference())
                .isEqualTo(Preference.RETURN_SUPPORT);
        assertThat(ChatRules.interpret("비율대로 40만원", CURRENT).preference()).isEqualTo(Preference.KEEP_RATIO);
        assertThat(ChatRules.interpret("지금 계획 유지할래", CURRENT).action()).isEqualTo(Action.KEEP);
        assertThat(ChatRules.interpret("왜 줄었어?", CURRENT).action()).isEqualTo(Action.QUESTION);
        var noAmount = ChatRules.interpret("좀 줄여줘", CURRENT);
        assertThat(noAmount.action()).isEqualTo(Action.REDUCE);
        assertThat(noAmount.targetBudget(CURRENT)).isNull();
    }

    @Test
    void agentReturnsEmptyWhenModelIsUnavailableSoRulesTakeOver() {
        ObjectProvider<ChatModel> none = mock();
        when(none.getIfAvailable()).thenReturn(null);
        assertThat(new ReviewChatAgent(none).converse("지시", "월 30만 원으로 줄여줘", new Object())).isEmpty();
    }
}
