package com.woori.childasset.planreview;

import static com.woori.childasset.planreview.integration.ReviewPartners.*;

import com.woori.childasset.planreview.adjustment.ChatRules;
import com.woori.childasset.planreview.adjustment.ReductionStrategies;
import com.woori.childasset.planreview.adjustment.SavingsReviewAgent;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigInteger;
import java.util.*;

/**
 * '내 조건으로 비교하기' 에이전트 도구. 요청 한 번마다 새로 만든다.
 * 조회 1번, 계산 최대 2번. 금액 배분은 모두 서버가 계산하고 BE3로 검증한다.
 * LLM은 보호자 말을 보고 어떤 계산을 할지 고르고, 실패 사유를 보고 다시 계산할지 보호자에게 물을지 정한다.
 */
public class ReviewChatTools {
    private static final Logger log = LoggerFactory.getLogger(ReviewChatTools.class);
    /** 저장한 맞춤안의 비교 번호. 화면에서는 strategy=AI_ALLOCATION(내 조건 맞춤안)으로 보인다. */
    static final int CUSTOM = 3;
    static final int MAX_CALCULATIONS = 2;

    private final ReviewWorkflow flow;
    private final UUID user;
    private final UUID eventId;
    private final UUID child;
    private final Plan plan;
    private final Conditions conditions;
    private final Planning planning;
    private final Map<String, String> names;
    private final String trend;
    private final String message;

    final List<String> used = new ArrayList<>();
    /** 도구가 LLM에 돌려준 결과. 답변 속 숫자가 여기 있는 값인지 확인하는 데 쓴다(출력 가드레일). */
    final List<String> outputs = new ArrayList<>();
    boolean lookedUp;
    int calculations;
    Long savedBudget;
    String savedSummary;

    ReviewChatTools(ReviewWorkflow flow, UUID user, UUID eventId, UUID child, Plan plan, Conditions conditions,
                    Planning planning, Map<String, String> names, String trend, String message) {
        this.flow = flow;
        this.user = user;
        this.eventId = eventId;
        this.child = child;
        this.plan = plan;
        this.conditions = conditions;
        this.planning = planning;
        this.names = names == null ? Map.of() : names;
        this.trend = trend == null ? "" : trend;
        this.message = message == null ? "" : message;
    }

    @Tool(name = "getPlanConditions",
            description = "지금 계획을 다시 조회한다. 같은 내용이 대화 맨 앞에 이미 있으니 보통은 부르지 않는다.")
    public String getPlanConditions() {
        return out(lookup());
    }

    /**
     * 계획·상품 조건을 처음부터 모델에게 같이 넘긴다. 작은 모델은 '조회 → 계산' 두 단계에서 조회 뒤에 멈추는 일이 많아,
     * 조회 단계를 없애 첫 행동이 바로 계산 도구 선택이 되게 한다. (도구 호출 기록에는 넣지 않는다)
     */
    public String preload() {
        String text = lookupText();
        lookedUp = true;
        return out(text);
    }

    private String lookup() {
        used.add("getPlanConditions");
        if (lookedUp) return "이미 조회했어요. 앞의 조회 결과를 쓰세요.";
        lookedUp = true;
        return lookupText();
    }

    private String lookupText() {
        var text = new StringBuilder();
        text.append("지금 월 납입 총액: ").append(won(plan.budgetKrw())).append('\n');
        var totals = ReductionStrategies.groupTotals(conditions, Map.of());
        text.append("자산군별 합계: ");
        totals.forEach((group, amount) -> { if (amount > 0) text.append(group).append(' ').append(won(amount)).append(", "); });
        text.setLength(text.length() - 2);
        text.append('\n');
        var profile = conditions.initialProfile();
        if (profile != null) {
            text.append("최초 투자성향: ").append(profile.investorType());
            if (profile.targetWeightsPercent() != null) text.append(", 목표 비율(%): ").append(profile.targetWeightsPercent());
            text.append('\n');
        }
        text.append("목표: ").append(won(plan.targetKrw())).append(", 목표일 ").append(plan.goalDate())
                .append(", 남은 납입 ").append(conditions.remainingPayments()).append("개월\n");
        if (!trend.isBlank()) text.append(trend).append('\n');
        text.append("상품:\n");
        for (Item item : conditions.items()) {
            text.append("- ").append(names.getOrDefault(item.itemId(), item.assetClass()))
                    .append(" [").append(group(item))
                    .append("EQUITY_FUND".equals(item.assetClass()) ? "·주식형" : "BOND_FUND".equals(item.assetClass()) ? "·채권형" : "")
                    .append("] 현재·최대 ").append(won(item.currentKrw()));
            if (fixed(item)) text.append(", 변경 불가");
            else text.append(", 최소 ").append(won(item.minimumKrw())).append(", ").append(won(item.stepKrw())).append(" 단위");
            text.append('\n');
        }
        text.append("금액만 말했으면 calculateByProfileRatio, 특정 자산군을 그대로 두라고 했으면 calculateWithFixed를 쓰세요.");
        return text.toString();
    }

    @Tool(name = "calculateByProfileRatio",
            description = "최초 투자성향 비율을 지키면서 월 납입 총액에 맞게 상품별 납입액을 서버가 계산하고 검증한다. 보호자가 금액만 말했을 때 쓴다. 실패하면 사유와 가능한 범위를 돌려준다.")
    public String calculateByProfileRatio(
            @ToolParam(description = "줄인 뒤 매달 넣을 총액(원). 예: '월 26만 원으로' → 260000, '5만 원 줄여줘' → 지금 총액 - 50000") long monthlyTotalKrw) {
        used.add("calculateByProfileRatio");
        return out(calculate(monthlyTotalKrw, Set.of(), "최초 성향 비율대로"));
    }

    @Tool(name = "calculateWithFixed",
            description = "지정한 자산군은 지금 금액 그대로 두고, 나머지 상품만 최초 투자성향 비율대로 줄여 월 납입 총액에 맞춘다. 서버가 계산하고 검증한다. 실패하면 사유와 가능한 범위를 돌려준다.")
    public String calculateWithFixed(
            @ToolParam(description = "줄인 뒤 매달 넣을 총액(원). 예: '펀드는 그대로 두고 5만 원 줄여줘' → 지금 총액 - 50000") long monthlyTotalKrw,
            @ToolParam(description = "그대로 둘 자산군. FUND(펀드 전체), EQUITY_FUND(주식형 펀드만), BOND_FUND(채권형 펀드만), DEPOSIT(예적금). '주식펀드 빼고'처럼 펀드 하나만 말하면 그 펀드만 고른다. 여러 개면 쉼표로: EQUITY_FUND,BOND_FUND") String fixedGroup) {
        used.add("calculateWithFixed");
        return out(fixed(monthlyTotalKrw, fixedGroup));
    }

    private String fixed(long monthlyTotalKrw, String fixedGroup) {
        var fixedClasses = ReductionStrategies.assetClassesOf(fixedGroup);
        if (fixedClasses.isEmpty()) return "실패: fixedGroup은 FUND, EQUITY_FUND, BOND_FUND, DEPOSIT 중 하나예요. 다시 호출하세요.";
        String name = groupName(fixedClasses);
        // 가드레일: 보호자가 말하지 않은 고정 조건을 LLM이 지어내지 못하게 한다. 계산 횟수에는 넣지 않는다.
        boolean mentioned = java.util.Arrays.stream(fixedGroup.strip().split("[,+/&\\s]+"))
                .allMatch(part -> ChatRules.mentionsGroup(message, part));
        if (!mentioned) {
            log.info("BE4 custom compare rejected invented fixed group {}", fixedGroup);
            return "실패: 보호자가 " + name + (name.equals("예적금") ? "을" : "를")
                    + " 그대로 두라고 말하지 않았어요. 금액만 말했으면 calculateByProfileRatio를 쓰세요.";
        }
        String label = name + (name.equals("예적금") ? "은" : "는") + " 그대로 두고";
        return calculate(monthlyTotalKrw, fixedClasses, label);
    }

    private String calculate(long budget, Set<String> fixedClasses, String label) {
        if (!lookedUp) return "실패: 먼저 getPlanConditions로 지금 계획을 조회하세요.";
        if (calculations >= MAX_CALCULATIONS)
            return "실패: 계산은 두 번까지예요. 더 계산하지 말고 보호자에게 어떤 조건을 바꿀지 물어보세요.";
        long current = plan.budgetKrw();
        if (budget > 0 && budget < 1_000)
            return "실패: 금액은 원 단위 정수예요. 예를 들어 26만 원은 260000이에요. 다시 호출하세요.";
        if (budget < 0 || budget >= current)
            return "실패: 지금 월 " + won(current) + "보다 적은 총액이어야 해요. 보호자에게 금액을 다시 물어보세요.";
        calculations++;
        var target = plan.withBudget(budget);
        var result = fixedClasses.isEmpty()
                ? ReductionStrategies.byProfileRatio(target, conditions, planning)
                : ReductionStrategies.withFixed(target, conditions, planning, fixedClasses);
        if (result.isEmpty()) {
            String reason = failureReason(budget, fixedClasses, label);
            log.info("BE4 custom compare calculation {} failed: {}", calculations, reason);
            return "실패: " + reason + remaining();
        }
        var compared = result.get().comparison();
        String explanation = explain(compared, label);
        try {
            flow.saveCustomOption(user, eventId, child, budget, compared, explanation,
                    new SavingsReviewAgent.Evidence(conditions, result.get().requested(), CUSTOM));
        } catch (ResponseStatusException failure) {
            return "실패: " + failure.getReason() + " 보호자에게 그대로 안내하세요.";
        } catch (RuntimeException failure) {
            return "실패: 맞춤안 저장은 모임장만 할 수 있어요. 보호자에게 그대로 안내하세요.";
        }
        savedBudget = budget;
        savedSummary = explanation;
        log.info("BE4 custom compare calculation {} saved: {} {}", calculations, label, compared.after());
        return "성공(" + label + "): 월 " + won(current) + " → " + won(budget) + ". " + explanation
                + " 목표일 예상액 " + won(compared.current().expectedKrw()) + " → " + won(compared.proposed().expectedKrw())
                + ", 목표 부족액 " + won(compared.current().shortfallKrw()) + " → " + won(compared.proposed().shortfallKrw())
                + ". 화면에 맞춤안 카드가 나와요. 보호자에게 결과를 한두 문장으로 설명하세요.";
    }

    private String out(String result) {
        outputs.add(result);
        return result;
    }

    private String remaining() {
        return calculations >= MAX_CALCULATIONS
                ? " 계산 기회를 다 썼어요. 보호자에게 어떤 조건을 바꿀지 물어보세요."
                : " 조건을 바꿔 한 번 더 계산하거나, 보호자에게 어떤 조건을 바꿀지 물어보세요.";
    }

    /** 왜 계산할 수 없는지와, 같은 조건에서 가능한 범위를 알려준다. */
    String failureReason(long budget, Set<String> fixedClasses, String label) {
        long lowest = 0, unit = 0;
        for (Item item : conditions.items()) {
            boolean keep = fixed(item) || fixedClasses.contains(item.assetClass());
            lowest += keep ? item.currentKrw() : floor(item);
            if (!keep) unit = BigInteger.valueOf(unit).gcd(BigInteger.valueOf(item.stepKrw())).longValue();
        }
        long current = plan.budgetKrw();
        if (budget < lowest)
            return label + " 줄이면 상품별 최소 납입액 때문에 월 " + won(lowest) + "까지만 줄일 수 있어요(최대 "
                    + won(current - lowest) + " 감액).";
        if (unit > 0 && (current - budget) % unit != 0) {
            long cut = current - budget;
            long down = cut / unit * unit;
            List<String> nearby = new ArrayList<>();
            for (long option : new long[] {down, down + unit})
                if (option > 0 && current - option >= lowest) nearby.add("월 " + won(current - option));
            return "납입 단위 때문에 줄이는 금액은 " + won(unit) + " 단위여야 해요."
                    + (nearby.isEmpty() ? "" : " 가능한 총액: " + String.join(" 또는 ", nearby) + ".");
        }
        return "상품 만기·납입 조건 때문에 " + label + " 월 " + won(budget) + "을 맞추는 배분이 없어요. 금액을 조금 바꿔 보세요.";
    }

    /** 무엇을 얼마나 줄였는지(서버 계산값)와 어떤 기준으로 나눴는지. */
    String explain(Compared result, String label) {
        var before = ReductionStrategies.groupTotals(conditions, result.before());
        var after = ReductionStrategies.groupTotals(conditions, result.after());
        List<String> cuts = new ArrayList<>(), kept = new ArrayList<>();
        for (var group : before.keySet()) {
            if (conditions.items().stream().noneMatch(item -> group(item).equals(group))) continue;
            long from = before.get(group), to = after.getOrDefault(group, from);
            if (from > to) cuts.add(group + "에서 " + won(from - to));
            else kept.add(group);
        }
        var text = new StringBuilder(label.equals("최초 성향 비율대로")
                ? "처음 정한 투자성향 비율이 유지되도록 나눴어요."
                : label.replace(" 두고", " 두고 나머지를 처음 정한 비율대로 나눴어요."));
        if (!cuts.isEmpty()) text.append(' ').append(String.join(", ", cuts)).append("을 줄였어요.");
        if (!kept.isEmpty()) {
            String joined = String.join("·", kept);
            text.append(' ').append(joined).append(hasFinalConsonant(joined) ? "은" : "는").append(" 그대로예요.");
        }
        return text.toString();
    }

    /** 한글 마지막 글자에 받침이 있으면 true (은/는 고르기). */
    static boolean hasFinalConsonant(String word) {
        char last = word.charAt(word.length() - 1);
        return last >= 0xAC00 && last <= 0xD7A3 && (last - 0xAC00) % 28 != 0;
    }

    static boolean fixed(Item item) {
        return "INSURANCE".equals(item.assetClass()) || item.stepKrw() <= 0;
    }

    static long floor(Item item) {
        if (fixed(item)) return item.currentKrw();
        long room = Math.max(0, item.currentKrw() - item.minimumKrw());
        return item.currentKrw() - room / item.stepKrw() * item.stepKrw();
    }

    static String groupName(Set<String> classes) {
        if (classes.equals(Set.of("EQUITY_FUND"))) return "주식형 펀드";
        if (classes.equals(Set.of("BOND_FUND"))) return "채권형 펀드";
        return classes.contains("BOND_FUND") ? "펀드" : "예적금";
    }

    static String group(Item item) {
        String asset = item.assetClass();
        if ("CASH".equals(asset) || "SAVINGS".equals(asset)) return "예적금";
        if ("BOND_FUND".equals(asset) || "EQUITY_FUND".equals(asset)) return "펀드";
        return "보험";
    }

    static String won(long amount) {
        return ReviewChatService.won(amount);
    }
}
