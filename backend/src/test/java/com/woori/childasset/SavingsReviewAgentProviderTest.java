package com.woori.childasset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.woori.childasset.global.llm.GuardedChatModel;
import com.woori.childasset.global.llm.LlmGuardProperties;
import com.woori.childasset.global.llm.LlmProvider;
import com.woori.childasset.global.llm.LlmUnavailableException;
import com.woori.childasset.global.llm.LlmUsageBudget;
import com.woori.childasset.global.llm.OutboundPromptInspector;
import com.woori.childasset.planreview.adjustment.AdditionalProductLookupTool;
import com.woori.childasset.planreview.adjustment.SavingsReviewAgent;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Provider를 바꿔도 BE4 Agent의 Tool Calling 흐름과 BE3 계산 결과가 같은지 확인한다.
 * 모델은 허용된 도구를 그대로 호출하는 스크립트이고, 외부 Provider 설정에서는 전송 검사·토큰 집계를 거친다.
 */
class SavingsReviewAgentProviderTest {
    private final SavingsReviewAgentTest fixture = new SavingsReviewAgentTest();

    /** 각 턴에서 노출된 유일한 도구를 호출하는 모델. 실제 Provider의 요청 형태만 흉내 낸다. */
    static final class ToolFollowingModel implements ChatModel {
        final List<Prompt> prompts = new ArrayList<>();

        @Override
        public ChatResponse call(Prompt prompt) {
            prompts.add(prompt);
            var options = (ToolCallingChatOptions) prompt.getOptions();
            var tool = options.getToolCallbacks().getFirst().getToolDefinition().name();
            var arguments = "compareSavingsOptions".equals(tool)
                    ? "{\"candidateId\":1,\"reason\":\"보험료를 유지하고 목표일 전에 쓸 수 있는 상품을 늘렸어요.\"}"
                    : "{}";
            var message = AssistantMessage.builder()
                    .toolCalls(List.of(new AssistantMessage.ToolCall(
                            "call-" + prompts.size(), "function", tool, arguments)))
                    .build();
            return new ChatResponse(List.of(new Generation(message)),
                    ChatResponseMetadata.builder().model("scripted")
                            .usage(new DefaultUsage(100, 20, 120)).build());
        }

        @Override
        public ToolCallingChatOptions getOptions() {
            return ToolCallingChatOptions.builder().build();
        }
    }

    private static SavingsReviewAgent agent(ChatModel model) {
        var beans = new DefaultListableBeanFactory();
        beans.registerSingleton("chatModel", model);
        return new SavingsReviewAgent(beans.getBeanProvider(ChatModel.class));
    }

    private static GuardedChatModel guarded(ChatModel model, LlmProvider provider, LlmUsageBudget budget) {
        var limits = new LlmGuardProperties(1_000_000, 2, Duration.ofSeconds(1), 24000,
                new BigDecimal("0.75"), new BigDecimal("4.50"));
        return new GuardedChatModel(model, provider, limits, new OutboundPromptInspector(24000), budget);
    }

    @ParameterizedTest
    @EnumSource(value = LlmProvider.class, names = {"OLLAMA", "OPENAI"})
    void reductionReviewProducesSamePartnerCalculatedOptionsForEitherProvider(LlmProvider provider) {
        fixture.givenBalance(2700000);
        var model = new ToolFollowingModel();
        var budget = new LlmUsageBudget(1_000_000, Clock.systemUTC());

        var options = agent(guarded(model, provider, budget))
                .prepare(fixture.review, fixture.plan, fixture.partner);

        assertThat(options).hasSize(2);
        var first = options.getFirst().comparison();
        var second = options.getLast().comparison();
        // BE3(partner)가 계산한 값만 쓴다: expected = balance + 2 x F1 배분.
        assertThat(first.after()).containsEntry("S1", 300000L).containsEntry("F1", 100000L);
        assertThat(first.proposed().expectedKrw()).isEqualTo(2900000);
        assertThat(second.after()).containsEntry("S1", 250000L).containsEntry("F1", 150000L);
        assertThat(second.proposed().expectedKrw()).isEqualTo(3000000);
        assertThat(second.proposed().shortfallKrw()).isZero();
        assertThat(options).allSatisfy(option -> assertThat(option.explanation()).doesNotContainPattern("\\d"));

        // 외부 Provider일 때만 토큰을 집계한다. 모든 턴의 프롬프트가 전송 검사를 통과했다.
        long expectedTokens = provider.external() ? 120L * model.prompts.size() : 0;
        assertThat(budget.used()).isEqualTo(expectedTokens);
        var inspector = new OutboundPromptInspector(24000);
        assertThat(model.prompts).allSatisfy(prompt -> assertThat(inspector.violation(prompt)).isEmpty());
    }

    @Test
    void increaseLookupSendsOnlyAmountAndMonthsAndReturnsPartnerCandidates() {
        var model = new ToolFollowingModel();
        var budget = new LlmUsageBudget(1_000_000, Clock.systemUTC());
        var candidate = new AdditionalProductLookupTool.Candidate(
                UUID.randomUUID().toString(), "시연 적금", "BE3 상품 평가 점수 0.8", "M12", 30000L);

        var result = agent(guarded(model, LlmProvider.OPENAI, budget))
                .lookupForIncrease(fixture.plan, true, 50000, 20000, 9, request -> List.of(candidate));

        assertThat(result).containsExactly(candidate);
        assertThat(model.prompts).hasSize(1);
        var sent = String.join("\n", model.prompts.getFirst().getInstructions().stream()
                .map(message -> message.getText()).toList());
        // 도구 결과(상품 후보)는 모델로 다시 보내지 않는다.
        assertThat(sent).contains("월 30000원", "잔여 9개월").doesNotContain("시연 적금", candidate.productId());
        assertThat(budget.used()).isEqualTo(120);
    }

    @Test
    void exhaustedBudgetFailsReviewWithoutCallingProvider() {
        fixture.givenBalance(2700000);
        var model = new ToolFollowingModel();
        var budget = new LlmUsageBudget(1, Clock.systemUTC());
        budget.record(1);

        assertThatThrownBy(() -> agent(guarded(model, LlmProvider.OPENAI, budget))
                .prepare(fixture.review, fixture.plan, fixture.partner))
                .isInstanceOf(LlmUnavailableException.class)
                .hasMessageContaining("AI_BUDGET_EXCEEDED");
        assertThat(model.prompts).isEmpty();
    }
}
