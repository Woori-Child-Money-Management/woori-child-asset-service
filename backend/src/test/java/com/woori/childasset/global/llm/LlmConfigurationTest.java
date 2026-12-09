package com.woori.childasset.global.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.model.ollama.autoconfigure.OllamaApiAutoConfiguration;
import org.springframework.ai.model.ollama.autoconfigure.OllamaChatAutoConfiguration;
import org.springframework.ai.model.openai.autoconfigure.OpenAiChatAutoConfiguration;
import org.springframework.ai.model.tool.autoconfigure.ToolCallingAutoConfiguration;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.retry.autoconfigure.SpringAiRetryAutoConfiguration;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.env.MockEnvironment;

class LlmConfigurationTest {
    // 실제 키가 아닌 합성 값. 네트워크 호출은 하지 않는다.
    private static final String SYNTHETIC_KEY = "synthetic-test-key";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    SpringAiRetryAutoConfiguration.class,
                    ToolCallingAutoConfiguration.class,
                    OllamaApiAutoConfiguration.class,
                    OllamaChatAutoConfiguration.class,
                    OpenAiChatAutoConfiguration.class))
            .withUserConfiguration(LlmConfiguration.class, OllamaClientConfiguration.class)
            .withPropertyValues(
                    "llm.guard.daily-token-limit=1000",
                    "llm.guard.max-concurrent-calls=2",
                    "llm.guard.acquire-timeout=1s",
                    "llm.guard.max-prompt-chars=24000",
                    "llm.guard.input-usd-per-million=",
                    "llm.guard.output-usd-per-million=");

    @Test
    void ollamaSelectionCreatesOnlyGuardedOllamaModel() {
        runner.withPropertyValues("spring.ai.model.chat=ollama").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBeansOfType(ChatModel.class)).hasSize(1);
            var model = (GuardedChatModel) context.getBean(ChatModel.class);
            assertThat(model.delegate()).isInstanceOf(OllamaChatModel.class);
        });
    }

    @Test
    void openAiSelectionCreatesOnlyGuardedOpenAiModel() {
        runner.withPropertyValues("spring.ai.model.chat=openai", "spring.ai.openai.api-key=" + SYNTHETIC_KEY,
                "spring.ai.openai.chat.model=gpt-5.4-mini", "spring.ai.openai.timeout=20s").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBeansOfType(ChatModel.class)).hasSize(1);
            var model = (GuardedChatModel) context.getBean(ChatModel.class);
            assertThat(model.delegate()).isInstanceOf(OpenAiChatModel.class);
            assertThat(((org.springframework.ai.openai.OpenAiChatOptions) model.getOptions()).getTimeout())
                    .isEqualTo(java.time.Duration.ofSeconds(20));
        });
    }

    @Test
    void noneSelectionCreatesNoModel() {
        runner.withPropertyValues("spring.ai.model.chat=none").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBeansOfType(ChatModel.class)).isEmpty();
        });
    }

    @Test
    void openAiWithoutKeyFailsStartupInsteadOfFallingBack() {
        runner.withPropertyValues("spring.ai.model.chat=openai", "spring.ai.openai.api-key=").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("OPENAI_API_KEY");
        });
    }

    @Test
    void providerMustBeExplicitAndKnown() {
        assertThatThrownBy(() -> LlmConfiguration.selectedProvider(new MockEnvironment()))
                .hasMessageContaining("LLM_PROVIDER");
        assertThatThrownBy(() -> LlmConfiguration.selectedProvider(
                new MockEnvironment().withProperty("spring.ai.model.chat", "gemini")))
                .hasMessageContaining("ollama, openai, none");
        assertThat(LlmConfiguration.selectedProvider(
                new MockEnvironment().withProperty("spring.ai.model.chat", " OpenAI ")
                        .withProperty("spring.ai.openai.api-key", SYNTHETIC_KEY)))
                .isEqualTo(LlmProvider.OPENAI);
    }

    @Test
    void ollamaUsesTimeoutClientInsteadOfAutoConfiguredOne() {
        runner.withPropertyValues("spring.ai.model.chat=ollama").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBeansOfType(OllamaApi.class)).hasSize(1).containsKey("ollamaApi");
        });
        runner.withPropertyValues("spring.ai.model.chat=ollama", "llm.ollama.read-timeout=0s")
                .run(context -> assertThat(context.getStartupFailure()).rootCause()
                        .hasMessageContaining("llm.ollama.read-timeout"));
    }

    @Test
    void stalledOllamaTimesOutWithBoundedRetries() throws Exception {
        // SSH 터널은 열려 있으나 GPU 서버가 응답하지 않는 상황. 로컬 루프백 서버만 쓴다.
        var hits = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            hits.incrementAndGet();
            try {
                Thread.sleep(2_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exchange.close();
        });
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        server.start();
        try {
            ollamaRunner("http://127.0.0.1:" + server.getAddress().getPort()).run(context -> {
                var model = context.getBean(ChatModel.class);
                long started = System.nanoTime();
                assertThatThrownBy(() -> model.call(new Prompt(new UserMessage("ping"))))
                        .isInstanceOf(LlmUnavailableException.class)
                        .extracting(e -> ((LlmUnavailableException) e).code())
                        .isEqualTo(LlmUnavailableException.Code.AI_TIMEOUT);
                long elapsedMs = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
                assertThat(hits).hasValue(2); // 최초 1회 + 재시도 1회
                assertThat(elapsedMs).isLessThan(1_500);
            });
        } finally {
            server.stop(0);
        }
    }

    @Test
    void unreachableOllamaFailsFastWithoutFallback() throws Exception {
        // 터널이 끊겨 포트가 닫힌 상황. 외부 Provider로 넘어가지 않고 해당 호출만 실패한다.
        int closedPort;
        try (var socket = new ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            closedPort = socket.getLocalPort();
        }
        ollamaRunner("http://127.0.0.1:" + closedPort).run(context -> {
            var model = (GuardedChatModel) context.getBean(ChatModel.class);
            assertThat(model.delegate()).isInstanceOf(OllamaChatModel.class);
            assertThatThrownBy(() -> model.call(new Prompt(new UserMessage("ping"))))
                    .isInstanceOf(LlmUnavailableException.class)
                    .extracting(e -> ((LlmUnavailableException) e).code())
                    .isEqualTo(LlmUnavailableException.Code.AI_CALL_FAILED);
        });
    }

    private ApplicationContextRunner ollamaRunner(String baseUrl) {
        return runner.withPropertyValues("spring.ai.model.chat=ollama",
                "spring.ai.ollama.base-url=" + baseUrl,
                "llm.ollama.connect-timeout=300ms", "llm.ollama.read-timeout=300ms",
                "spring.ai.retry.max-attempts=1", "spring.ai.retry.backoff.initial-interval=10ms",
                "spring.ai.retry.backoff.max-interval=10ms");
    }

    @Test
    void targetLabelsLocationAndRejectsMismatchedProvider() {
        assertThat(LlmConfiguration.selectedTarget(new MockEnvironment(), LlmProvider.OLLAMA)).isEqualTo("local");
        assertThat(LlmConfiguration.selectedTarget(
                new MockEnvironment().withProperty("llm.target", " OnPrem "), LlmProvider.OLLAMA)).isEqualTo("onprem");
        assertThat(LlmConfiguration.selectedTarget(
                new MockEnvironment().withProperty("llm.target", "aws"), LlmProvider.OLLAMA)).isEqualTo("aws");
        assertThat(LlmConfiguration.selectedTarget(new MockEnvironment(), LlmProvider.OPENAI)).isEqualTo("external");
        assertThatThrownBy(() -> LlmConfiguration.selectedTarget(
                new MockEnvironment().withProperty("llm.target", "external"), LlmProvider.OLLAMA))
                .hasMessageContaining("local, onprem, aws");
        assertThatThrownBy(() -> LlmConfiguration.selectedTarget(
                new MockEnvironment().withProperty("llm.target", "onprem"), LlmProvider.OPENAI))
                .hasMessageContaining("external");
        runner.withPropertyValues("spring.ai.model.chat=ollama", "llm.target=gcp")
                .run(context -> assertThat(context).hasFailed());
    }
}
