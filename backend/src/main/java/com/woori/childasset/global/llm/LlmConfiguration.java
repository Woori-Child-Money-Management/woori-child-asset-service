package com.woori.childasset.global.llm;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.time.Clock;
import java.time.Duration;

/**
 * {@code spring.ai.model.chat}(= LLM_PROVIDER)로 고른 ChatModel 하나만 쓰고, 그 모델에 호출 제한을 씌운다.
 * 설정이 잘못되면 다른 Provider로 넘어가지 않고 기동에 실패한다.
 */
@Configuration(proxyBeanMethods = false)
public class LlmConfiguration {
    static final String PROVIDER_PROPERTY = "spring.ai.model.chat";

    @Bean
    static BeanPostProcessor llmGuardPostProcessor(Environment environment) {
        return new GuardPostProcessor(environment);
    }

    static final class GuardPostProcessor implements BeanPostProcessor {
        private static final Logger log = LoggerFactory.getLogger(LlmConfiguration.class);

        private final LlmProvider provider;
        private final LlmGuardProperties limits;
        private final LlmUsageBudget budget;
        private final OutboundPromptInspector inspector;
        private final Duration callTimeout;

        GuardPostProcessor(Environment environment) {
            this.provider = selectedProvider(environment);
            this.limits = Binder.get(environment)
                    .bind("llm.guard", LlmGuardProperties.class)
                    .orElseThrow(() -> new IllegalStateException("llm.guard 설정이 필요합니다."));
            this.budget = new LlmUsageBudget(limits.dailyTokenLimit(), Clock.systemUTC());
            this.inspector = new OutboundPromptInspector(limits.maxPromptChars());
            // OpenAiChatOptions의 호출별 기본 timeout(60초)이 이 값을 덮어쓰지 않도록 매 호출에 다시 적용한다.
            this.callTimeout = provider == LlmProvider.OPENAI
                    ? Binder.get(environment).bind("spring.ai.openai.timeout", Duration.class)
                            .orElse(Duration.ofSeconds(60))
                    : null;
            log.info("LLM provider={} model={} external={} callTimeout={} dailyTokenLimit={} maxConcurrentCalls={}",
                    provider.value(), modelName(environment, provider), provider.external(), callTimeout,
                    limits.dailyTokenLimit(), limits.maxConcurrentCalls());
        }

        @Override
        public Object postProcessAfterInitialization(Object bean, String beanName) {
            if (bean instanceof ChatModel model && !(bean instanceof GuardedChatModel))
                return new GuardedChatModel(model, provider, limits, inspector, budget, callTimeout);
            return bean;
        }
    }

    static LlmProvider selectedProvider(Environment environment) {
        String configured = environment.getProperty(PROVIDER_PROPERTY);
        if (configured == null || configured.isBlank())
            throw new IllegalStateException(PROVIDER_PROPERTY + "(LLM_PROVIDER)를 명시해야 합니다.");
        LlmProvider provider = LlmProvider.parse(configured);
        if (provider == LlmProvider.OPENAI && !hasText(environment.getProperty("spring.ai.openai.api-key"))
                && !hasText(environment.getProperty("spring.ai.openai.chat.api-key")))
            // 빈 키는 SDK가 인증 없는 호출로 처리하므로 기동 단계에서 막는다. 키 값은 출력하지 않는다.
            throw new IllegalStateException("LLM_PROVIDER=openai에는 OPENAI_API_KEY가 필요합니다.");
        return provider;
    }

    private static String modelName(Environment environment, LlmProvider provider) {
        return switch (provider) {
            case OLLAMA -> environment.getProperty("spring.ai.ollama.chat.options.model", "");
            case OPENAI -> environment.getProperty("spring.ai.openai.chat.model", "");
            case NONE -> "";
        };
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
