package com.woori.childasset.global.llm;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 외부 Provider로 보내기 직전 프롬프트에 개인정보·계좌·인증정보 형태의 값이 있는지 검사한다.
 * Agent가 보내는 정보는 계획 항목 UUID, 상품 조건 문구, 금액, 날짜뿐이므로 아래 형태가 나오면 설계 위반으로 보고 전송하지 않는다.
 * 위반 시 규칙 이름만 남기고 일치한 값은 로그나 예외에 남기지 않는다.
 */
public final class OutboundPromptInspector {
    /** 숫자·영문·하이픈이 바로 붙어 있으면 UUID 등 다른 식별자의 일부로 본다. */
    private static final String L = "(?<![0-9A-Za-z-])";
    private static final String R = "(?![0-9A-Za-z-])";

    private record Rule(String name, Pattern pattern, Predicate<String> confirm) {
        Rule(String name, String regex) {
            this(name, Pattern.compile(regex), match -> true);
        }
    }

    private static final List<Rule> RULES = List.of(
            new Rule("EMAIL", "[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}"),
            new Rule("RESIDENT_NUMBER", L + "\\d{6}-?[1-8]\\d{6}" + R),
            new Rule("PHONE_NUMBER", L + "0(?:1[016789]|2|[3-6][1-5]|70)[-. ]?\\d{3,4}[-. ]?\\d{4}" + R),
            new Rule("CARD_NUMBER", L + "\\d{4}([- ]?)\\d{4}\\1\\d{4}\\1\\d{4}" + R),
            // 날짜(YYYY-MM-DD, 8자리)는 제외하고 숫자 10자리 이상인 하이픈 구분 번호를 계좌번호로 본다.
            new Rule("ACCOUNT_NUMBER", Pattern.compile(L + "\\d{2,6}-\\d{2,6}-\\d{2,8}(?:-\\d{1,6})?" + R),
                    match -> match.replace("-", "").length() >= 10),
            new Rule("JWT", "eyJ[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]{5,}\\."),
            new Rule("BEARER_TOKEN", "(?i)bearer\\s+[A-Za-z0-9._~+/-]{10,}"),
            new Rule("API_KEY", "(?:sk-[A-Za-z0-9_-]{16,}|AKIA[0-9A-Z]{16})"));

    private final int maxPromptChars;

    public OutboundPromptInspector(int maxPromptChars) {
        if (maxPromptChars <= 0) throw new IllegalStateException("llm.guard.max-prompt-chars는 양수여야 합니다.");
        this.maxPromptChars = maxPromptChars;
    }

    /** 위반이 있으면 전송하지 않고 예외를 던진다. */
    public void inspect(Prompt prompt) {
        violation(prompt).ifPresent(rule -> {
            throw new LlmUnavailableException(LlmUnavailableException.Code.AI_OUTBOUND_DATA_BLOCKED, rule);
        });
    }

    public Optional<String> violation(Prompt prompt) {
        List<String> texts = texts(prompt);
        long total = texts.stream().mapToLong(String::length).sum();
        if (total > maxPromptChars) return Optional.of("PROMPT_TOO_LARGE");
        for (String text : texts) {
            for (Rule rule : RULES) {
                Matcher matcher = rule.pattern().matcher(text);
                while (matcher.find()) {
                    if (rule.confirm().test(matcher.group())) return Optional.of(rule.name());
                }
            }
        }
        return Optional.empty();
    }

    static List<String> texts(Prompt prompt) {
        List<String> texts = new ArrayList<>();
        for (Message message : prompt.getInstructions()) {
            add(texts, message.getText());
            if (message instanceof AssistantMessage assistant)
                assistant.getToolCalls().forEach(call -> add(texts, call.arguments()));
            if (message instanceof ToolResponseMessage response)
                response.getResponses().forEach(item -> add(texts, item.responseData()));
        }
        return texts;
    }

    private static void add(List<String> texts, String text) {
        if (text != null && !text.isEmpty()) texts.add(text);
    }
}
