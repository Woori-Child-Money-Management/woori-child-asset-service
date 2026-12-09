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
    static final String TARGET_PROPERTY = "llm.target";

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
            String target = selectedTarget(environment, provider);
            // APP 서버마다 이 한 줄을 비교해 Provider·위치·모델·주소가 같은지 확인한다. 키 값은 출력하지 않는다.
            log.info("LLM provider={} target={} model={} endpoint={} external={} callTimeout={} dailyTokenLimit={}"
                            + " maxConcurrentCalls={}",
                    provider.value(), target, modelName(environment, provider), endpoint(environment, provider),
                    provider.external(), callTimeout, limits.dailyTokenLimit(), limits.maxConcurrentCalls());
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

    /**
     * 추론 서버 위치 라벨(LLM_TARGET). Provider와 분리해 기록하고 조합만 검증한다.
     * ollama: local | onprem | aws (기본 local), openai: external (기본 external), none: 무시.
     * 위치는 주소로만 바뀌므로 동작은 같고, 잘못된 조합은 기동 단계에서 막는다.
     */
    static String selectedTarget(Environment environment, LlmProvider provider) {
        String raw = environment.getProperty(TARGET_PROPERTY, "").trim().toLowerCase(java.util.Locale.ROOT);
        return switch (provider) {
            case NONE -> raw.isEmpty() ? "none" : raw;
            case OLLAMA -> {
                if (raw.isEmpty()) yield "local";
                if (!java.util.Set.of("local", "onprem", "aws").contains(raw))
                    throw new IllegalStateException("LLM_PROVIDER=ollama의 LLM_TARGET은 local, onprem, aws 중 하나여야 합니다: " + raw);
                yield raw;
            }
            case OPENAI -> {
                if (!raw.isEmpty() && !raw.equals("external"))
                    throw new IllegalStateException("LLM_PROVIDER=openai의 LLM_TARGET은 external이어야 합니다: " + raw);
                yield "external";
            }
        };
    }

    private static String endpoint(Environment environment, LlmProvider provider) {
        return switch (provider) {
            case OLLAMA -> environment.getProperty("spring.ai.ollama.base-url", "");
            case OPENAI -> environment.getProperty("spring.ai.openai.base-url", "default");
            case NONE -> "";
        };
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
