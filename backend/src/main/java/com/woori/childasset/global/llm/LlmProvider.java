package com.woori.childasset.global.llm;

import java.util.Arrays;
import java.util.Locale;

/**
 * 명시적으로 선택하는 추론 Provider. 값은 {@code spring.ai.model.chat}과 같다.
 * 외부 Provider로의 자동 Fallback은 없다. 선택한 Provider가 실패하면 해당 작업만 실패한다.
 */
public enum LlmProvider {
    OLLAMA("ollama", false),
    OPENAI("openai", true),
    /** ChatModel을 만들지 않는다. AI 검토만 503으로 실패하고 일반 금융 API는 동작한다. */
    NONE("none", false);

    private final String value;
    private final boolean external;

    LlmProvider(String value, boolean external) {
        this.value = value;
        this.external = external;
    }

    public String value() {
        return value;
    }

    /** 사용자 데이터가 회사 밖 API로 전송되는 Provider인지 여부. */
    public boolean external() {
        return external;
    }

    public static LlmProvider parse(String raw) {
        String normalized = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        return Arrays.stream(values())
                .filter(provider -> provider.value.equals(normalized))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "LLM_PROVIDER는 ollama, openai, none 중 하나여야 합니다: " + normalized));
    }
}
