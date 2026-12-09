package com.woori.childasset.global.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.List;

// 모든 값은 형식만 맞춘 합성 데이터다.
class OutboundPromptInspectorTest {
    private final OutboundPromptInspector inspector = new OutboundPromptInspector(24000);

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "보호자 메일 test.user@example.com 확인 | EMAIL",
            "연락처 010-0000-0000 | PHONE_NUMBER",
            "연락처 01000000000 | PHONE_NUMBER",
            "번호 000101-3000000 | RESIDENT_NUMBER",
            "카드 0000-0000-0000-0000 | CARD_NUMBER",
            "계좌 000-000000-00000 | ACCOUNT_NUMBER",
            "auth eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ4In0.sig | JWT",
            "Authorization: Bearer abcdefghijklmnop | BEARER_TOKEN",
            "key sk-proj-0000000000000000abcd | API_KEY"
    })
    void blocksPersonalAccountAndCredentialShapes(String text, String rule) {
        assertThat(inspector.violation(new Prompt(new UserMessage(text)))).contains(rule);
        assertThatThrownBy(() -> inspector.inspect(new Prompt(new UserMessage(text))))
                .isInstanceOf(LlmUnavailableException.class)
                .hasMessageContaining("AI_OUTBOUND_DATA_BLOCKED:" + rule)
                // 일치한 원문 값은 예외에 남기지 않는다.
                .hasMessageNotContaining(text);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"budgetKrw\":400000,\"targetKrw\":3000000,\"goalDate\":\"2027-01-01\"}",
            "simulationId=6f1c2a3b-0101-2345-6789-0123456789ab itemId=00000000-0000-0000-0000-000000010000",
            "미실행 시연 계획 · 기존 상품/옵션과 납입기간 유지 · SAVINGS:WOORI-DEMO-01",
            "월 1250000원, 잔여 18개월에 맞는 상품 후보를 조회해 주세요.",
            "{\"candidateId\":1,\"reason\":\"보험료를 유지하고 목표일 전 사용 가능한 상품을 늘렸어요.\"}"
    })
    void allowsAgentPlanningFacts(String text) {
        assertThat(inspector.violation(new Prompt(new UserMessage(text)))).isEmpty();
    }

    @Test
    void inspectsToolArgumentsAndToolResults() {
        var call = AssistantMessage.builder()
                .toolCalls(List.of(new AssistantMessage.ToolCall("1", "function", "compareSavingsOptions",
                        "{\"reason\":\"010-0000-0000\"}")))
                .build();
        assertThat(inspector.violation(new Prompt(List.of(new SystemMessage("s"), call)))).contains("PHONE_NUMBER");

        var result = ToolResponseMessage.builder()
                .responses(List.of(new ToolResponseMessage.ToolResponse("1", "findSavingsOptions",
                        "{\"owner\":\"test.user@example.com\"}")))
                .build();
        assertThat(inspector.violation(new Prompt(List.of(new SystemMessage("s"), result)))).contains("EMAIL");
    }

    @Test
    void blocksOversizedPrompt() {
        var small = new OutboundPromptInspector(10);
        assertThat(small.violation(new Prompt(new UserMessage("12345678901")))).contains("PROMPT_TOO_LARGE");
    }
}
