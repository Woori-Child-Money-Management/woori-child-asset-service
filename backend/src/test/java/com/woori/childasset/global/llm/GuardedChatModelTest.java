package com.woori.childasset.global.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openai.core.http.Headers;
import com.openai.errors.RateLimitException;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.openai.OpenAiChatOptions;

import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

class GuardedChatModelTest {
    static final Prompt SAFE = new Prompt(new UserMessage("월 50000원, 잔여 9개월에 맞는 상품 후보를 조회해 주세요."));

    static LlmGuardProperties limits(long dailyTokens, int concurrent) {
        return new LlmGuardProperties(dailyTokens, concurrent, Duration.ofMillis(50), 24000,
                new BigDecimal("0.75"), new BigDecimal("4.50"));
    }

    static ChatResponse reply(int input, int output) {
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder().content("ok").build())),
                ChatResponseMetadata.builder().model("test-model")
                        .usage(new DefaultUsage(input, output, input + output)).build());
    }

    static class FakeModel implements ChatModel {
        final AtomicInteger calls = new AtomicInteger();
        final Function<Prompt, ChatResponse> answer;

        FakeModel(Function<Prompt, ChatResponse> answer) {
            this.answer = answer;
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            calls.incrementAndGet();
            return answer.apply(prompt);
        }

        @Override
        public ToolCallingChatOptions getOptions() {
            return ToolCallingChatOptions.builder().build();
        }
    }

    static GuardedChatModel guarded(FakeModel model, LlmProvider provider, LlmGuardProperties limits,
                                    LlmUsageBudget budget) {
        return new GuardedChatModel(model, provider, limits, new OutboundPromptInspector(24000), budget);
    }

    static LlmUsageBudget budget(long limit) {
        return new LlmUsageBudget(limit, Clock.fixed(Instant.parse("2026-12-09T00:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void exposesDelegateOptionsSoAgentToolCallingIsUnchanged() {
        var model = new FakeModel(prompt -> reply(1, 1));
        var guarded = guarded(model, LlmProvider.OPENAI, limits(100, 1), budget(100));
        assertThat(guarded.getOptions()).isInstanceOf(ToolCallingChatOptions.class);
    }

    @Test
    void externalCallRecordsTokensAndStopsAtDailyBudgetWithoutSending() {
        var model = new FakeModel(prompt -> reply(60, 50));
        var budget = budget(100);
        var guarded = guarded(model, LlmProvider.OPENAI, limits(100, 1), budget);

        guarded.call(SAFE);
        assertThat(budget.used()).isEqualTo(110);
        assertThatThrownBy(() -> guarded.call(SAFE))
                .isInstanceOf(LlmUnavailableException.class)
                .extracting(e -> ((LlmUnavailableException) e).code())
                .isEqualTo(LlmUnavailableException.Code.AI_BUDGET_EXCEEDED);
        assertThat(model.calls).hasValue(1);
    }

    @Test
    void budgetResetsOnNextUtcDay() {
        var now = new java.util.concurrent.atomic.AtomicReference<>(Instant.parse("2026-12-09T23:59:00Z"));
        var clock = new Clock() {
            public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            public Clock withZone(java.time.ZoneId zone) { return this; }
            public Instant instant() { return now.get(); }
        };
        var budget = new LlmUsageBudget(10, clock);
        budget.record(10);
        assertThatThrownBy(budget::ensureAvailable).isInstanceOf(LlmUnavailableException.class);
        now.set(Instant.parse("2026-12-10T00:00:01Z"));
        budget.ensureAvailable();
        assertThat(budget.used()).isZero();
    }

    @Test
    void blockedPromptIsNeverSentToExternalProvider() {
        var model = new FakeModel(prompt -> reply(1, 1));
        var guarded = guarded(model, LlmProvider.OPENAI, limits(100, 1), budget(100));
        assertThatThrownBy(() -> guarded.call(new Prompt(new UserMessage("연락처 010-0000-0000"))))
                .isInstanceOf(LlmUnavailableException.class)
                .hasMessageContaining("AI_OUTBOUND_DATA_BLOCKED:PHONE_NUMBER");
        assertThat(model.calls).hasValue(0);
    }

    @Test
    void localProviderIsNotInspectedOrBudgeted() {
        var model = new FakeModel(prompt -> reply(500, 500));
        var budget = budget(1);
        var guarded = guarded(model, LlmProvider.OLLAMA, limits(1, 1), budget);
        guarded.call(new Prompt(new UserMessage("연락처 010-0000-0000")));
        guarded.call(SAFE);
        assertThat(model.calls).hasValue(2);
        assertThat(budget.used()).isZero();
    }

    @Test
    void concurrentCallsAboveLimitFailFastAsBusy() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var model = new FakeModel(prompt -> {
            entered.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return reply(1, 1);
        });
        var guarded = guarded(model, LlmProvider.OPENAI, limits(1000, 1), budget(1000));
        var first = new Thread(() -> guarded.call(SAFE));
        first.start();
        entered.await();
        try {
            assertThatThrownBy(() -> guarded.call(SAFE))
                    .isInstanceOf(LlmUnavailableException.class)
                    .hasMessageContaining("AI_BUSY");
        } finally {
            release.countDown();
            first.join();
        }
        guarded.call(SAFE);
        assertThat(model.calls).hasValue(2);
    }

    @Test
    void localProviderIsAlsoConcurrencyLimited() throws Exception {
        // 공유 GPU(온프레미스·AWS Ollama)도 프로세스별 동시 호출 상한을 넘기면 대기 없이 AI_BUSY로 끝난다.
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var model = new FakeModel(prompt -> {
            entered.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return reply(1, 1);
        });
        var guarded = guarded(model, LlmProvider.OLLAMA, limits(1000, 1), budget(1000));
        var first = new Thread(() -> guarded.call(SAFE));
        first.start();
        entered.await();
        try {
            assertThatThrownBy(() -> guarded.call(SAFE)).hasMessageContaining("AI_BUSY");
        } finally {
            release.countDown();
            first.join();
        }
        assertThat(model.calls).hasValue(1);
    }

    @Test
    void providerErrorsAreMappedToCodesWithoutFallback() {
        var rateLimited = RateLimitException.builder().headers(Headers.builder().build()).build();
        var limited = new FakeModel(prompt -> { throw rateLimited; });
        assertThatThrownBy(() -> guarded(limited, LlmProvider.OPENAI, limits(100, 1), budget(100)).call(SAFE))
                .isInstanceOf(LlmUnavailableException.class)
                .extracting(e -> ((LlmUnavailableException) e).code())
                .isEqualTo(LlmUnavailableException.Code.AI_RATE_LIMITED);

        var slow = new FakeModel(prompt -> {
            throw new IllegalStateException("io", new SocketTimeoutException("read timed out"));
        });
        assertThatThrownBy(() -> guarded(slow, LlmProvider.OPENAI, limits(100, 1), budget(100)).call(SAFE))
                .extracting(e -> ((LlmUnavailableException) e).code())
                .isEqualTo(LlmUnavailableException.Code.AI_TIMEOUT);
        assertThat(slow.calls).hasValue(1);
    }

    @Test
    void configuredCallTimeoutOverridesOpenAiPerCallDefault() {
        // Spring AI 2.0.1: OpenAiChatOptions.timeout 기본 60초가 spring.ai.openai.timeout을 덮어쓴다.
        var sent = new java.util.concurrent.atomic.AtomicReference<Prompt>();
        var model = new FakeModel(prompt -> {
            sent.set(prompt);
            return reply(1, 1);
        }) {
            @Override
            public OpenAiChatOptions getOptions() {
                return OpenAiChatOptions.builder().build();
            }
        };
        assertThat(model.getOptions().getTimeout()).isEqualTo(Duration.ofSeconds(60));
        var guarded = new GuardedChatModel(model, LlmProvider.OPENAI, limits(100, 1),
                new OutboundPromptInspector(24000), budget(100), Duration.ofSeconds(20));

        var options = (OpenAiChatOptions) guarded.getOptions();
        assertThat(options.getTimeout()).isEqualTo(Duration.ofSeconds(20));
        guarded.call(new Prompt(SAFE.getInstructions(), OpenAiChatOptions.builder().model("m").build()));
        var delivered = (OpenAiChatOptions) sent.get().getOptions();
        assertThat(delivered.getTimeout()).isEqualTo(Duration.ofSeconds(20));
        assertThat(delivered.getModel()).isEqualTo("m");
    }

    @Test
    void estimatesCostFromConfiguredUnitPrices() {
        var guarded = guarded(new FakeModel(p -> reply(1, 1)), LlmProvider.OPENAI, limits(100, 1), budget(100));
        // 1,000,000 입력 x 0.75 + 100,000 출력 x 4.50 / 1M
        assertThat(guarded.estimatedUsd(1_000_000, 100_000)).isEqualTo("1.200000");
    }
}
