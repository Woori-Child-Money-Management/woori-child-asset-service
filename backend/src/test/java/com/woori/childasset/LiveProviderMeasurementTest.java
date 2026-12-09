package com.woori.childasset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.woori.childasset.global.llm.GuardedChatModel;
import com.woori.childasset.global.llm.LlmConfiguration;
import com.woori.childasset.global.llm.LlmGuardProperties;
import com.woori.childasset.global.llm.LlmProvider;
import com.woori.childasset.global.llm.LlmUnavailableException;
import com.woori.childasset.global.llm.LlmUsageBudget;
import com.woori.childasset.global.llm.OutboundPromptInspector;
import com.woori.childasset.planreview.adjustment.AdditionalProductLookupTool;
import com.woori.childasset.planreview.adjustment.SavingsReviewAgent;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.openai.autoconfigure.OpenAiChatAutoConfiguration;
import org.springframework.ai.model.tool.autoconfigure.ToolCallingAutoConfiguration;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * 실제 외부 Provider에 연결해 BE4 Agent의 Tool Calling, 계산 일치, 동시 처리 시간, 토큰·비용, 오류 처리를 측정한다.
 * 유료 호출이므로 BE4_TEST_LIVE_PROVIDER=true와 OPENAI_API_KEY가 있을 때만 실행한다. 입력은 모두 합성 데이터다.
 * 결과는 build/reports/llm-live/report.md에 쓴다(키·프롬프트 본문은 기록하지 않음).
 */
@Tag("integration")
@EnabledIfEnvironmentVariable(named = "BE4_TEST_LIVE_PROVIDER", matches = "true")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class LiveProviderMeasurementTest {
    static final BigDecimal INPUT_USD = new BigDecimal(env("LLM_INPUT_USD_PER_MILLION", "0.75"));
    static final BigDecimal OUTPUT_USD = new BigDecimal(env("LLM_OUTPUT_USD_PER_MILLION", "4.50"));
    /** 이 측정 전체의 토큰 상한. 넘으면 더 호출하지 않는다. */
    static final LlmUsageBudget SHARED_BUDGET =
            new LlmUsageBudget(Long.parseLong(env("LLM_TEST_TOKEN_LIMIT", "300000")), Clock.systemUTC());
    static final List<String> REPORT = Collections.synchronizedList(new ArrayList<>());

    static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    static ApplicationContextRunner runner(String... overrides) {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        ToolCallingAutoConfiguration.class, OpenAiChatAutoConfiguration.class))
                .withUserConfiguration(LlmConfiguration.class)
                .withPropertyValues(
                        "spring.ai.model.chat=openai",
                        "spring.ai.openai.api-key=" + env("OPENAI_API_KEY", ""),
                        "spring.ai.openai.timeout=" + env("OPENAI_TIMEOUT", "20s"),
                        "spring.ai.openai.max-retries=" + env("OPENAI_MAX_RETRIES", "1"),
                        "spring.ai.openai.chat.model=" + env("OPENAI_MODEL", "gpt-5.4-mini"),
                        "spring.ai.openai.chat.max-completion-tokens=2048",
                        "spring.ai.openai.chat.reasoning-effort=" + env("OPENAI_REASONING_EFFORT", "none"),
                        "spring.ai.openai.chat.parallel-tool-calls=false",
                        "spring.ai.openai.chat.store=false",
                        "llm.guard.daily-token-limit=1000000",
                        "llm.guard.max-concurrent-calls=4",
                        "llm.guard.acquire-timeout=30s",
                        "llm.guard.max-prompt-chars=24000",
                        "llm.guard.input-usd-per-million=" + INPUT_USD,
                        "llm.guard.output-usd-per-million=" + OUTPUT_USD)
                .withPropertyValues(overrides);
    }

    /** 실제 Provider 호출별 지연·토큰을 기록한다. */
    static final class Recording implements ChatModel {
        final ChatModel delegate;
        final AtomicLong calls = new AtomicLong(), input = new AtomicLong(), output = new AtomicLong();
        final List<Long> latencies = Collections.synchronizedList(new ArrayList<>());

        Recording(ChatModel delegate) {
            this.delegate = delegate;
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            long started = System.nanoTime();
            var response = delegate.call(prompt);
            latencies.add(Duration.ofNanos(System.nanoTime() - started).toMillis());
            calls.incrementAndGet();
            var usage = response.getMetadata().getUsage();
            if (usage != null) {
                input.addAndGet(usage.getPromptTokens() == null ? 0 : usage.getPromptTokens());
                output.addAndGet(usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens());
            }
            return response;
        }

        @Override
        public ChatOptions getOptions() {
            return delegate.getOptions();
        }

        BigDecimal usd() {
            return INPUT_USD.multiply(BigDecimal.valueOf(input.get()))
                    .add(OUTPUT_USD.multiply(BigDecimal.valueOf(output.get())))
                    .divide(BigDecimal.valueOf(1_000_000), 6, RoundingMode.HALF_UP);
        }
    }

    record Run(long wallMs, Recording usage, List<SavingsReviewAgent.Candidate> options) {}

    static SavingsReviewAgent agent(ChatModel model) {
        var beans = new DefaultListableBeanFactory();
        beans.registerSingleton("chatModel", model);
        return new SavingsReviewAgent(beans.getBeanProvider(ChatModel.class));
    }

    static final Duration CALL_TIMEOUT = org.springframework.boot.convert.DurationStyle.detectAndParse(
            env("OPENAI_TIMEOUT", "20s"));

    static ChatModel guarded(Recording recording, Duration callTimeout) {
        var limits = new LlmGuardProperties(1_000_000, 4, Duration.ofSeconds(30), 24000, INPUT_USD, OUTPUT_USD);
        return new GuardedChatModel(recording, LlmProvider.OPENAI, limits,
                new OutboundPromptInspector(24000), SHARED_BUDGET, callTimeout);
    }

    static void withProvider(Consumer<ChatModel> body, String... overrides) {
        runner(overrides).run(context -> {
            assertThat(context).hasNotFailed();
            var configured = (GuardedChatModel) context.getBean(ChatModel.class);
            body.accept(configured.delegate());
        });
    }

    static Run review(ChatModel provider) {
        return review(provider, CALL_TIMEOUT);
    }

    static Run review(ChatModel provider, Duration callTimeout) {
        var fixture = new SavingsReviewAgentTest();
        fixture.givenBalance(2720000);
        var recording = new Recording(provider);
        long started = System.nanoTime();
        var options = agent(guarded(recording, callTimeout)).prepare(fixture.review, fixture.plan, fixture.partner);
        return new Run(Duration.ofNanos(System.nanoTime() - started).toMillis(), recording, options);
    }

    @Test
    @Order(1)
    void toolCallingMatchesPartnerCalculationsAtConcurrency1to4() {
        withProvider(provider -> {
            for (int users : new int[] {1, 2, 4}) {
                List<Callable<Run>> jobs = new ArrayList<>();
                for (int i = 0; i < users; i++) jobs.add(() -> review(provider));
                List<Run> runs = new ArrayList<>();
                long started = System.nanoTime();
                try (var pool = Executors.newFixedThreadPool(users)) {
                    for (var future : pool.invokeAll(jobs)) runs.add(future.get());
                } catch (Exception failure) {
                    throw new AssertionError("동시 " + users + "명 검토 실패: " + failure, failure);
                }
                long batchMs = Duration.ofNanos(System.nanoTime() - started).toMillis();
                for (Run run : runs) {
                    // 두 안은 서버(BE3)가 계산한다. 모델은 추천(순서)만 정하므로 순서는 보지 않는다.
                    assertThat(run.options()).extracting(o -> o.comparison().proposed().expectedKrw())
                            .containsExactlyInAnyOrder(2920000L, 3020000L);
                    assertThat(run.usage().calls.get()).isPositive();
                    assertThat(run.options().getFirst().explanation()).contains("추천해요");
                }
                for (int i = 0; i < runs.size(); i++) {
                    var r = runs.get(i);
                    REPORT.add("| %d | %d | %d | %d | %s | %d | %d | %s |".formatted(users, i + 1, r.wallMs(),
                            r.usage().calls.get(), r.usage().latencies, r.usage().input.get(),
                            r.usage().output.get(), r.usage().usd().toPlainString()));
                }
                REPORT.add("| %d | batch | %d | | | | | |".formatted(users, batchMs));
            }
        });
    }

    @Test
    @Order(2)
    void increaseLookupCallsToolOnceAndReturnsPartnerCandidates() {
        withProvider(provider -> {
            var plan = new SavingsReviewAgentTest().plan;
            var candidate = new AdditionalProductLookupTool.Candidate(UUID.randomUUID().toString(), "모의 자유적금",
                    "BE3 상품 평가 점수 0.8", "M12", 30000L);
            var recording = new Recording(provider);
            long started = System.nanoTime();
            var result = agent(guarded(recording, CALL_TIMEOUT)).lookupForIncrease(plan, true, 50000, 20000, 9,
                    request -> List.of(candidate));
            assertThat(result).containsExactly(candidate);
            REPORT.add("| increase | 1 | %d | %d | %s | %d | %d | %s |".formatted(
                    Duration.ofNanos(System.nanoTime() - started).toMillis(), recording.calls.get(),
                    recording.latencies, recording.input.get(), recording.output.get(), recording.usd()));
        });
    }

    @Test
    @Order(3)
    void timeoutIsReportedAsAiTimeoutWithoutFallback() {
        withProvider(provider -> {
            var started = System.nanoTime();
            assertThatThrownBy(() -> review(provider, Duration.ofMillis(1)))
                    .isInstanceOf(LlmUnavailableException.class)
                    .extracting(e -> ((LlmUnavailableException) e).code())
                    .isEqualTo(LlmUnavailableException.Code.AI_TIMEOUT);
            REPORT.add("| timeout(1ms, retry 0) | AI_TIMEOUT | %d ms |".formatted(
                    Duration.ofNanos(System.nanoTime() - started).toMillis()));
        }, "spring.ai.openai.timeout=1ms", "spring.ai.openai.max-retries=0");
    }

    @Test
    @Order(4)
    void invalidKeyIsReportedAsAuthFailure() {
        withProvider(provider -> {
            assertThatThrownBy(() -> review(provider))
                    .isInstanceOf(LlmUnavailableException.class)
                    .extracting(e -> ((LlmUnavailableException) e).code())
                    .isEqualTo(LlmUnavailableException.Code.AI_AUTH_FAILED);
            REPORT.add("| invalid key | AI_AUTH_FAILED | |");
        }, "spring.ai.openai.api-key=sk-invalid-test-key-000000000000", "spring.ai.openai.max-retries=0");
    }

    @AfterAll
    static void writeReport() throws IOException {
        var lines = new ArrayList<String>();
        lines.add("# Live provider measurement");
        lines.add("");
        lines.add("model=" + env("OPENAI_MODEL", "gpt-5.4-mini") + " reasoning=" + env("OPENAI_REASONING_EFFORT", "none")
                + " unitUsd(in/out per 1M)=" + INPUT_USD + "/" + OUTPUT_USD
                + " totalTokens=" + SHARED_BUDGET.used());
        lines.add("");
        lines.add("| users | run | wall ms | calls | call ms | input tok | output tok | est. USD |");
        lines.add("|---|---|---|---|---|---|---|---|");
        lines.addAll(REPORT);
        Path out = Path.of("build/reports/llm-live/report.md");
        Files.createDirectories(out.getParent());
        Files.write(out, lines);
        lines.forEach(System.out::println);
    }
}
