package com.woori.childasset.planreview.adjustment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 감액 상담 채팅 에이전트 실행기. 도구 여러 개를 모델에 주고, 모델이 보호자 말에 맞는 도구를 스스로 골라 호출한다.
 * 도구 결과를 보고 다시 판단하는 과정을 반복한 뒤, 마지막 답변 문장을 돌려준다.
 * Spring AI의 ChatModel만 사용하므로 Ollama 외의 모델(OpenAI 등)로 바꿔도 이 코드는 그대로 쓴다.
 */
@Component
public class ReviewChatAgent {
    private static final Logger log = LoggerFactory.getLogger(ReviewChatAgent.class);
    static final int MAX_TURNS = 5;

    private final ObjectProvider<ChatModel> models;

    public ReviewChatAgent(ObjectProvider<ChatModel> models) {
        this.models = models;
    }

    /**
     * @param tools @Tool 메서드를 가진 객체. 어떤 도구를 부를지는 모델이 정한다.
     * @return 모델의 최종 답변. 모델이 없거나 실패하면 빈 값이고, 호출자는 규칙 기반으로 처리한다.
     */
    public Optional<String> converse(String instructions, String message, Object tools) {
        try {
            var model = models.getIfAvailable();
            if (model == null) return Optional.empty();
            var settings = ((ToolCallingChatOptions) model.getOptions()).mutate()
                    .toolCallbacks(List.of(ToolCallbacks.from(tools))).build();
            var manager = ToolCallingManager.builder().build();
            List<Message> history = new ArrayList<>(List.of(new SystemMessage(instructions), new UserMessage(message)));
            for (int turn = 0; turn < MAX_TURNS; turn++) {
                var prompt = new Prompt(history, settings);
                var reply = model.call(prompt);
                if (reply.hasToolCalls()) {
                    log.info("BE4 review chat agent turn {} calls {}", turn + 1, reply.getResult().getOutput()
                            .getToolCalls().stream().map(call -> call.name() + call.arguments()).toList());
                    history = new ArrayList<>(manager.executeToolCalls(prompt, reply).conversationHistory());
                    continue;
                }
                String text = reply.getResult() == null ? null : reply.getResult().getOutput().getText();
                if (text == null || text.isBlank()) return Optional.empty();
                log.info("BE4 review chat agent answered after {} turn(s)", turn + 1);
                return Optional.of(text.strip());
            }
            log.warn("BE4 review chat agent did not finish in {} turns", MAX_TURNS);
            return Optional.empty();
        } catch (RuntimeException failure) {
            log.warn("BE4 review chat agent failed, using rules: {}", failure.toString());
            return Optional.empty();
        }
    }
}
