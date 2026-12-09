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
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.env.MockEnvironment;

class LlmConfigurationTest {
    // 실제 키가 아닌 합성 값. 네트워크 호출은 하지 않는다.
    private static final String SYNTHETIC_KEY = "synthetic-test-key";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    ToolCallingAutoConfiguration.class,
                    OllamaApiAutoConfiguration.class,
                    OllamaChatAutoConfiguration.class,
                    OpenAiChatAutoConfiguration.class))
            .withUserConfiguration(LlmConfiguration.class)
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
}
