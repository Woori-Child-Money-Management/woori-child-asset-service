package com.woori.childasset.planreview;

import static com.woori.childasset.planreview.integration.ReviewPartners.*;

import com.woori.childasset.planreview.adjustment.ChatIntent;
import com.woori.childasset.planreview.adjustment.ChatIntent.Action;
import com.woori.childasset.planreview.adjustment.ChatIntent.Preference;
import com.woori.childasset.planreview.adjustment.ChatRules;
import com.woori.childasset.planreview.adjustment.ReviewChatAgent;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 내 조건으로 비교하기. 보호자 문장과 도구 3개(조회·성향 비율 계산·고정 후 계산)를 LLM에 주고,
 * LLM이 어떤 계산을 할지 고른다. 금액 배분은 서버가 계산·검증하고, 실패하면 사유를 LLM에 돌려줘
 * 다시 계산하거나 보호자에게 물어보게 한다. 대화 내용은 저장하지 않고, 맞춤안만 검토 결과로 저장한다.
 * 모델을 쓸 수 없으면 규칙 해석으로 같은 도구를 대신 실행한다.
 */
@Service
public class ReviewChatService {
    /**
     * @param action           REDUCE(맞춤안 저장됨), KEEP(유지 의사), QUESTION(그 외 안내·질문)
     * @param monthlyBudgetKrw 저장한 맞춤안의 월 총액. 없으면 null
     * @param interpretedBy    MODEL(에이전트) 또는 RULES(규칙 대체)
     * @param tools            이번 답변에서 에이전트가 호출한 도구(순서대로)
     */
    public record ChatReply(String action, Long monthlyBudgetKrw, String preference, String reply,
                            String interpretedBy, List<String> tools) {}

    static final int MAX_MESSAGE = 300;

    static final String INSTRUCTIONS = """
            너는 자녀 목돈 저축 앱 '첫WON'의 납입 상담 에이전트다. 가구의 월 가용금액이 3개월 연속 줄어 보호자와 상담 중이다.
            보호자의 조건을 듣고 기존 상품 안에서 월 납입액을 줄인 맞춤안을 만든다. 금액 배분은 서버 도구가 계산한다.
            순서:
            1. getPlanConditions로 지금 계획을 한 번 조회한다.
            2. 보호자가 금액만 말했으면 calculateByProfileRatio, '펀드는 그대로'처럼 특정 자산군을 유지하라고 했으면 calculateWithFixed를 부른다.
               'N만 원 줄여줘'는 지금 총액에서 N만 원을 뺀 총액, 'N만 원으로'는 그 총액을 넣는다.
            3. 계산이 실패하면 사유와 가능한 범위를 읽고, 보호자 조건을 지키는 선에서 한 번 더 계산하거나 보호자에게 어떤 조건을 바꿀지 물어본다.
               보호자가 고정하라고 한 자산군은 보호자 허락 없이 줄이지 않는다.
            4. 계산이 성공하면 결과를 한두 문장으로 설명한다.
            금액을 말하지 않았으면 계산하지 말고 얼마로 줄일지 물어본다. 질문에는 조회 결과를 바탕으로 답한다.
            '이전 대화'가 있으면 이어서 이해한다. 직전 맞춤안의 금액·유지 조건을 이어받고, '~도'는 직전 조건에 더하는 말이다.
            '그래', '그렇게 해줘'는 직전에 상담이 제안한 것을 하라는 뜻이다. 이어받은 조건으로 도구를 다시 부른다.
            '~하면?', '~두면?'처럼 조건을 바꿔 물으면 되묻지 말고 바로 계산 도구를 불러 결과로 답한다. 이전 대화에 붙은 '(만든 맞춤안: …)' 메모는 따라 쓰지 않는다.
            숫자는 도구 결과에 있는 값만 쓴다. 계획 확정·유지는 보호자가 화면 버튼으로 한다.
            'X 빼고', 'X는 건드리지 말고'는 X를 그대로 두라는 뜻이다. 주식형·채권형 펀드 하나만 말하면 fixedGroup에 EQUITY_FUND·BOND_FUND를 쓴다.
            calculateWithFixed로 만든 안은 '목표 비율을 유지했다'고 말하지 않는다.
            '안심하셔도 돼요', '괜찮아요'처럼 보호자 대신 판단하지 않고, 사실만 말한다. '보호자'라고 부르지 말고 직접 말한다.
            도구, 서버, 계산 시작 같은 내부 진행 상황은 말하지 않는다. 한국어 존댓말 '~요'체로 세 문장 이내, 마크다운 없이 쓴다.
            """;

    private final ReviewWorkflow flow;
    private final ReviewStore store;
    private final ReviewChatAgent agent;

    // ReviewWorkflow는 트랜잭션 프록시라 필드(flow.store)를 직접 읽으면 null이다. 저장소는 따로 주입받는다.
    public ReviewChatService(ReviewWorkflow flow, ReviewStore store, ReviewChatAgent agent) {
        this.flow = flow;
        this.store = store;
        this.agent = agent;
    }

    /** 화면이 보내는 최근 대화 한 줄. role은 user(보호자) 또는 agent(상담). */
    public record Turn(String role, String text) {}
    static final int MAX_TURNS_KEPT = 6;

    public ChatReply chat(UUID user, UUID eventId, UUID child, String message) {
        return chat(user, eventId, child, message, List.of());
    }

    public ChatReply chat(UUID user, UUID eventId, UUID child, String message, List<Turn> history) {
        List<Turn> recent = recent(history);
        if (child == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "상담할 자녀를 선택해 주세요.");
        if (message == null || message.isBlank() || message.length() > MAX_MESSAGE)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "메시지를 1~300자로 입력해 주세요.");
        String text = message.strip();
        var detail = flow.detail(user, eventId, child);
        var event = detail.event();
        if (!"OPEN".equals(event.status()) || !"DECREASE".equals(event.direction()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "진행 중인 하락 안내에서만 상담할 수 있어요.");
        var planning = connected(flow.planningProvider());
        Plan plan = planning.current(event.familyId(), child);
        long current = plan.budgetKrw();
        var intent = ChatRules.interpret(text, current);
        // 사람 가드레일: '지금대로 할래'처럼 유지를 말하면 모델을 거치지 않고 유지 버튼 안내만 한다.
        // 유지·확정은 보호자가 버튼으로만 하므로, 모델이 계산을 제안하거나 다른 말을 덧붙이지 않게 한다.
        if (intent.action() == Action.KEEP) return compose(intent, current, "RULES");
        // '왜 알림이 왔어?'는 시연에서 꼭 나오는 질문이라, 모델이 조회를 빠뜨려도 틀리지 않게
        // 백엔드가 가진 실제 가용금액 추이로 답한다. (숫자는 모두 확정된 분석 결과)
        if (ChatRules.asksWhyAlert(text) && detail.availabilityTrend() != null)
            return new ChatReply("QUESTION", null, intent.preference().name(),
                    alertReason(detail.availabilityTrend(), current), "RULES", List.of());
        var tools = new ReviewChatTools(flow, user, eventId, child, plan, planning.conditions(plan),
                planning, store.productNames(plan.planId(), plan.revisionNo()),
                trend(detail.availabilityTrend(), event.detectedMonth()), userSaid(text, recent));

        var answer = agent.converse(INSTRUCTIONS,
                conversation(recent) + "지금 월 납입 총액: " + won(current) + "\n보호자: " + text, tools);
        String reply = null;
        String by = answer.isPresent() ? "MODEL" : "RULES";
        if (answer.isPresent()) {
            // 출력 가드레일: 도구 결과에 없는 금액을 말한 문장은 지운다.
            List<String> sources = new java.util.ArrayList<>(tools.outputs);
            sources.add(won(current));
            recent.forEach(turn -> sources.add(turn.text()));
            String kept = grounded(answer.get(), sources);
            // 출력 가드레일: 맞춤안을 만들지 못했는데 '줄였어요'처럼 다 된 것처럼 말하면 그 문장을 지운다.
            // 계산이 실패했으면 모델 말보다 실패 사유(가능한 범위)를 그대로 보여준다.
            if (tools.savedBudget == null) kept = withoutDoneClaims(kept);
            String failure = tools.savedBudget == null && lastFailure(tools) != null ? firstSentences(lastFailure(tools)) : "";
            if (!failure.isBlank()) kept = failure + " 어떻게 할까요?";
            if (kept.isBlank() && tools.savedBudget != null)
                kept = savedReply(current, tools);
            if (!kept.isBlank()) reply = withoutProgressTalk(kept);
        }
        // 안전망: 보호자가 금액을 분명히 말했는데 모델이 계산 도구를 쓰지 않았거나 모델을 쓸 수 없으면,
        // 규칙으로 읽은 조건으로 같은 도구를 서버가 대신 실행한다. (작은 로컬 모델의 도구 누락 대비)
        Long target = intent.action() == Action.REDUCE ? intent.targetBudget(current) : null;
        String conditionText = text;
        // 안전망 2: "그래"처럼 동의만 했는데 모델이 계산하지 않으면, 직전 상담이 말한 가능한 금액("월 ○원까지만")과
        // 앞에서 보호자가 말한 유지 조건으로 같은 도구를 대신 실행한다.
        if (target == null && ChatRules.agrees(text)) {
            target = suggestedBudget(recent);
            conditionText = userSaid(text, recent);
        }
        // 안전망 3: "채권펀드랑 주식펀드만 유지하면?"처럼 조건만 바꿔 물었는데 모델이 계산하지 않으면,
        // 이전 대화의 금액(직전 맞춤안·제안 금액·보호자가 말한 금액)으로 대신 계산한다.
        if (target == null && ChatRules.fixedGroup(text) != null) target = historyBudget(recent);
        if (tools.savedBudget == null && tools.calculations == 0 && target != null && target >= 0 && target < current) {
            if (answer.isPresent())
                org.slf4j.LoggerFactory.getLogger(ReviewChatService.class)
                        .info("BE4 custom compare safety net: model did not calculate, running tools for {}", target);
            if (!tools.lookedUp) tools.getPlanConditions();
            String group = ChatRules.fixedGroup(conditionText);
            String result = group != null ? tools.calculateWithFixed(target, group) : tools.calculateByProfileRatio(target);
            reply = result.startsWith("실패:") ? firstSentences(result.substring(3)) + " 어떻게 할까요?"
                    : savedReply(current, tools);
            if (answer.isPresent()) by = "MODEL+RULES";
        }
        if (reply == null) reply = answer.isPresent() ? withoutProgressTalk("") : compose(intent, current, by).reply();
        String action = tools.savedBudget != null ? "REDUCE" : intent.action() == Action.KEEP ? "KEEP" : "QUESTION";
        return new ChatReply(action, tools.savedBudget, intent.preference().name(), reply, by, List.copyOf(tools.used));
    }

    private static final java.util.regex.Pattern UNTIL = java.util.regex.Pattern.compile(
            "월\\s*([\\d,]+(?:\\s*만(?:\\s*[\\d,]+)?)?\\s*원?)\\s*까지만");

    private static final java.util.regex.Pattern MEMO = java.util.regex.Pattern.compile("맞춤안:\\s*월\\s*([\\d,]+)\\s*원");

    /** 이전 대화에서 가장 최근 금액: 상담이 제안한 "○원까지만" → 만든 맞춤안 메모 → 보호자가 말한 금액. */
    static Long historyBudget(List<Turn> recent) {
        for (int i = recent.size() - 1; i >= 0; i--) {
            String said = recent.get(i).text();
            if ("agent".equals(recent.get(i).role())) {
                var until = UNTIL.matcher(said);
                if (until.find()) return ChatRules.amount(until.group(1)).orElse(null);
                var memo = MEMO.matcher(said);
                if (memo.find()) return Long.parseLong(memo.group(1).replace(",", ""));
            } else {
                var amount = ChatRules.amount(said);
                if (amount.isPresent()) return amount.get();
            }
        }
        return null;
    }

    /** 직전 상담 답에서 "월 211,000원까지만"처럼 제안한 금액. 없으면 null. */
    static Long suggestedBudget(List<Turn> recent) {
        for (int i = recent.size() - 1; i >= 0; i--) {
            if (!"agent".equals(recent.get(i).role())) continue;
            var found = UNTIL.matcher(recent.get(i).text());
            return found.find() ? ChatRules.amount(found.group(1)).orElse(null) : null;
        }
        return null;
    }

    private static String savedReply(long current, ReviewChatTools tools) {
        return "월 " + won(current) + "에서 " + won(tools.savedBudget) + "으로 줄인 맞춤안이에요. " + tools.savedSummary;
    }

    private static String lastFailure(ReviewChatTools tools) {
        if (tools.outputs.isEmpty()) return null;
        String last = tools.outputs.get(tools.outputs.size() - 1);
        return last.startsWith("실패:") ? last.substring(3) : null;
    }

    private static String firstSentences(String text) {
        return Arrays.stream(text.strip().split("(?<=[.!?。])\\s+"))
                .filter(sentence -> !sentence.matches("(?s).*(호출|도구|계산 기회|보호자에게).*"))
                // fixedGroup, EQUITY_FUND처럼 모델에게만 쓰는 영문 이름이 든 문장은 보호자에게 보이지 않게 한다.
                .filter(sentence -> !sentence.matches("(?s).*[A-Za-z]+_[A-Za-z_]+.*|(?s).*\\b[a-z]+[A-Z][A-Za-z]*\\b.*"))
                .collect(Collectors.joining(" ")).strip();
    }

    private static final java.util.regex.Pattern AMOUNT = java.util.regex.Pattern.compile(
            "(\\d[\\d,]*)\\s*만(?:\\s*(\\d[\\d,]*))?\\s*원?|(\\d[\\d,]*)\\s*원");

    /** 문장 속 금액(원). '1,483만 7,107원' → 14837107, '26만 원' → 260000, '72,500원' → 72500 */
    static List<Long> amounts(String text) {
        List<Long> found = new java.util.ArrayList<>();
        var matcher = AMOUNT.matcher(text == null ? "" : text);
        while (matcher.find()) {
            if (matcher.group(3) != null) found.add(Long.parseLong(matcher.group(3).replace(",", "")));
            else found.add(Long.parseLong(matcher.group(1).replace(",", "")) * 10_000
                    + (matcher.group(2) == null ? 0 : Long.parseLong(matcher.group(2).replace(",", ""))));
        }
        return found;
    }

    /** 출력 가드레일: 답변 문장 속 금액이 모두 도구 결과에 있는 값일 때만 그 문장을 남긴다. */
    static String grounded(String reply, List<String> sources) {
        var allowed = sources.stream().flatMap(source -> amounts(source).stream()).collect(Collectors.toSet());
        return Arrays.stream(reply.split("(?<=[.!?。])\\s+"))
                .filter(sentence -> {
                    boolean ok = allowed.containsAll(amounts(sentence));
                    if (!ok) org.slf4j.LoggerFactory.getLogger(ReviewChatService.class)
                            .info("BE4 custom compare dropped sentence with numbers not in tool results: {}", sentence);
                    return ok;
                })
                .collect(Collectors.joining(" ")).strip();
    }

    /** 실제로 맞춤안이 없는데 '줄였어요', '조정했어요'처럼 끝난 일처럼 말한 문장을 지운다. */
    static String withoutDoneClaims(String reply) {
        return Arrays.stream(reply.split("(?<=[.!?。])\\s+"))
                .filter(sentence -> !sentence.matches("(?s).*(줄였|조정했|조정하였|맞췄|맞추었|나눴|나누었|만들었|바꿨|적용했|정했)(어요|습니다|다).*"))
                // 아직 하지 않은 일을 약속만 하는 문장도 지운다. ("만들겠습니다", "줄여 드릴게요")
                .filter(sentence -> !sentence.matches("(?s).*((만들|줄이|조정하|맞추|나누|바꾸|계산하|짜)겠|(만들어|줄여|맞춰|나눠|바꿔|계산해|짜)\\s*(드릴|볼)게).*"))
                .collect(Collectors.joining(" ")).strip();
    }

    /** '계산을 시작했어요', '서버가 검증해요'처럼 내부 진행을 말하는 문장은 보호자에게 보이지 않게 지운다. */
    static String withoutProgressTalk(String reply) {
        // 화면이 이전 대화에 붙인 "(만든 맞춤안: 월 ○원)" 메모를 모델이 따라 쓰면 지운다.
        reply = reply.replaceAll("\\s*[\\(\\[]\\s*(만든|직전)\\s*맞춤안[^\\)\\]]*[\\)\\]]", "");
        String kept = Arrays.stream(reply.split("(?<=[.!?。])\\s+"))
                .filter(sentence -> !sentence.matches("(?s).*(계산을\\s*시작|계산\\s*시작|시작했|기다려|계산\\s*중|서버|도구|호출|계산해\\s*볼게|다시\\s*계산해|계산하겠|계산해\\s*드릴).*"))
                .collect(Collectors.joining(" ")).strip();
        return kept.isEmpty() ? "얼마로, 어떤 조건으로 줄일지 알려 주시면 맞춰서 다시 짜 볼게요." : kept;
    }

    /** 규칙 대체 경로에서 금액을 확인하는 짧은 답변. */
    static String reduceReply(long current, long budget, Preference preference) {
        String lead = "월 " + won(current) + "에서 " + won(budget) + "으로 줄여 볼게요.";
        return lead + switch (preference) {
            case RETURN_SUPPORT -> " 펀드는 그대로 둘게요.";
            case KEEP_RATIO -> " 처음 정한 비율대로 줄일게요.";
            case NONE -> "";
        };
    }

    /** 최근 대화만 남긴다. 역할이 이상하거나 빈 줄은 버리고, 한 줄은 300자까지. (서버에 저장하지 않음) */
    static List<Turn> recent(List<Turn> history) {
        if (history == null) return List.of();
        var kept = history.stream()
                .filter(turn -> turn != null && turn.text() != null && !turn.text().isBlank()
                        && ("user".equals(turn.role()) || "agent".equals(turn.role())))
                .map(turn -> new Turn(turn.role(), turn.text().strip().length() > MAX_MESSAGE
                        ? turn.text().strip().substring(0, MAX_MESSAGE) : turn.text().strip()))
                .toList();
        return kept.subList(Math.max(0, kept.size() - MAX_TURNS_KEPT), kept.size());
    }

    /** 모델에 넘길 이전 대화. 없으면 빈 문자열. */
    static String conversation(List<Turn> recent) {
        if (recent.isEmpty()) return "";
        var text = new StringBuilder("이전 대화 (오래된 순):\n");
        recent.forEach(turn -> text.append("user".equals(turn.role()) ? "보호자: " : "상담: ").append(turn.text()).append('\n'));
        return text.append('\n').toString();
    }

    /** 고정 조건 가드레일이 볼 보호자 말: 앞에서 보호자가 한 말까지 포함한다. ("주식펀드 빼고" → "그래") */
    static String userSaid(String text, List<Turn> recent) {
        var said = new StringBuilder();
        recent.stream().filter(turn -> "user".equals(turn.role())).forEach(turn -> said.append(turn.text()).append('\n'));
        return said.append(text).toString();
    }

    /** 하락 안내를 받은 이유. 처음 기준과 최근 달 가용금액, 지금 월 납입액만으로 만든다. */
    static String alertReason(ReviewStore.AvailabilityTrend trend, long current) {
        var text = new StringBuilder("월 가용금액이 처음 기준 ").append(won(trend.baselineAvailableKrw())).append("에서 ");
        var months = trend.months();
        for (int i = 0; i < months.size(); i++) {
            var month = months.get(i);
            text.append(month.month().getMonthValue()).append("월 ").append(won(month.availableKrw()))
                    .append(i == months.size() - 1 ? "으로 " : ", ");
        }
        text.append(months.size()).append("개월 연속 줄었어요.");
        if (!months.isEmpty() && months.get(months.size() - 1).availableKrw() < current)
            text.append(" 지금 매달 넣는 ").append(won(current)).append("보다 적어져서, 납입액을 다시 볼 수 있게 안내를 드렸어요.");
        else
            text.append(" 그래서 지금 납입 계획을 다시 볼 수 있게 안내를 드렸어요.");
        return text.toString();
    }

    /** 조회 도구에 넣을 월 가용금액 추이. */
    static String trend(ReviewStore.AvailabilityTrend trend, Object detectedMonth) {
        if (trend == null) return "";
        var text = new StringBuilder("월 가용금액: 처음 기준 ").append(won(trend.baselineAvailableKrw()));
        for (var month : trend.months()) text.append(" → ").append(month.month()).append(' ').append(won(month.availableKrw()));
        return text.append(" (최근 달 ").append(detectedMonth).append(')').toString();
    }

    /** 규칙 대체 경로의 답변. */
    static ChatReply compose(ChatIntent intent, long current, String by) {
        String preference = intent.preference().name();
        return switch (intent.action()) {
            case KEEP -> new ChatReply("KEEP", null, preference,
                    "지금 계획을 그대로 유지할까요? 아래 '네, 유지할게요'를 누르면 이번 안내를 닫아요.", by, List.of());
            case QUESTION -> new ChatReply("QUESTION", null, preference, answerOrHelp(intent.answer(), current), by, List.of());
            case REDUCE -> {
                Long target = intent.targetBudget(current);
                if (target == null) yield new ChatReply("REDUCE", null, preference,
                        "지금 매달 " + won(current) + "을 넣고 있어요. 얼마로 줄일지 알려 주세요. 예: '월 30만 원으로 줄여줘'", by, List.of());
                if (target < 0) yield new ChatReply("REDUCE", null, preference,
                        "줄이려는 금액이 지금 매달 넣는 " + won(current) + "보다 커요. 다시 알려 주세요.", by, List.of());
                if (target >= current) yield new ChatReply("REDUCE", null, preference,
                        "지금 매달 " + won(current) + "을 넣고 있어요. 그보다 적은 금액으로 알려 주세요.", by, List.of());
                yield new ChatReply("REDUCE", target, preference, reduceReply(current, target, intent.preference()), by, List.of());
            }
        };
    }

    private static String answerOrHelp(String answer, long current) {
        String grounded = answer == null ? "" : Arrays.stream(answer.split("(?<=[.!?。])\\s+"))
                .filter(sentence -> !sentence.matches("(?s).*\\d.*"))
                .collect(Collectors.joining(" ")).strip();
        String help = "줄이고 싶으면 '월 30만 원으로 줄여줘', 펀드를 지키고 싶으면 '펀드는 그대로 두고 줄여줘'처럼 말씀해 주세요.";
        return grounded.isEmpty() ? "지금 매달 " + won(current) + "을 넣고 있어요. " + help : grounded + " " + help;
    }

    static String won(long amount) {
        if (amount != 0 && amount % 10_000 == 0) return String.format(Locale.KOREA, "%,d만 원", amount / 10_000);
        return String.format(Locale.KOREA, "%,d원", amount);
    }
}
