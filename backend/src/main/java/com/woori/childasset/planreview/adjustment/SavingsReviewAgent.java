package com.woori.childasset.planreview.adjustment;

import static com.woori.childasset.planreview.integration.ReviewPartners.*;

import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.*;

@Component
public class SavingsReviewAgent {
    public record Evidence(
            Conditions conditions, Map<String, Long> requestedAmounts, int comparisonNumber) {}

    public record Candidate(Compared comparison, String explanation, Evidence evidence) {}

    private final ObjectProvider<ChatModel> models;

    public SavingsReviewAgent(ObjectProvider<ChatModel> models) {
        this.models = models;
    }

    /** 상승 검토 전용. 기존 계획과 기존 상품에 배정할 금액은 호출자가 검증한 값을 받는다. */
    public List<AdditionalProductLookupTool.Candidate> lookupForIncrease(
            Plan plan, boolean includeNewProducts, long additionalMonthlyKrw,
            long allocatedToExistingKrw, int remainingMonths,
            AdditionalProductLookupTool.CandidateSource source) {
        if (!includeNewProducts) return List.of();
        if (additionalMonthlyKrw < 0 || allocatedToExistingKrw < 0
                || allocatedToExistingKrw > additionalMonthlyKrw)
            throw new IllegalArgumentException("추가 납입 예산과 기존 상품 배정액을 확인하세요.");
        long remaining = additionalMonthlyKrw - allocatedToExistingKrw;
        if (remaining == 0) return List.of();

        var request = new AdditionalProductLookupTool.Request(
                plan.planId(), plan.revisionNo(), remaining, remainingMonths);
        var tool = new AdditionalProductLookupTool(request, source);
        var callback = ToolCallbacks.from(tool)[0];
        var model = connected(models);
        var settings = ((ToolCallingChatOptions) model.getOptions()).mutate()
                .toolCallbacks(List.of(callback)).build();
        var reply = model.call(new Prompt(List.of(
                new SystemMessage("보호자가 신규 상품 조회를 선택했습니다. 제공된 조회 도구를 인자 없이 한 번 호출하세요."),
                new UserMessage("월 " + remaining + "원, 잔여 " + remainingMonths + "개월에 맞는 상품 후보를 조회해 주세요.")),
                settings));
        var calls = reply.getResult().getOutput().getToolCalls();
        if (calls.size() != 1 || !callback.getToolDefinition().name().equals(calls.getFirst().name()))
            throw new IllegalStateException("신규 상품 후보 조회 도구 호출이 필요합니다.");
        // 서버가 확정한 인자만 사용한다. BE3의 순위와 선정 근거를 그대로 반환한다.
        return tool.findAdditionalProductCandidates();
    }

    /**
     * 감액 검토. 서버가 비율 유지안·수익 보완안을 계산·검증하고, 두 안이 다르면 모델이 가족 상황에 맞는 안을 추천한다.
     * 추천안을 먼저 반환하므로 화면에서 첫 카드로 표시된다. 모델을 쓸 수 없으면 투자성향 기본 순서를 사용한다.
     */
    public List<Candidate> prepare(UUID reviewId, Plan plan, Planning planning) {
        var conditions = planning.conditions(plan);
        var options = ReductionStrategies.calculate(plan, conditions, planning);
        if (options.isEmpty()) return List.of();
        if (options.size() == 1) {
            var only = options.getFirst();
            return List.of(candidate(only, only.strategy().description, conditions));
        }

        var choice = recommend(reviewId, plan, conditions, options);
        var recommended = choice == null ? ReductionStrategies.defaultFor(conditions) : choice.strategy();
        List<Candidate> ordered = new ArrayList<>();
        for (var option : options) {
            if (option.strategy() != recommended) continue;
            String text = choice == null
                    ? option.strategy().description + " 투자성향을 기준으로 먼저 보여드려요."
                    : option.strategy().label + "을 추천해요. " + recommendedReason(choice.reason(), option.strategy());
            ordered.add(candidate(option, text, conditions));
        }
        for (var option : options) {
            if (option.strategy() == recommended) continue;
            ordered.add(candidate(option, "비교용 " + option.strategy().label + "이에요. "
                    + option.strategy().description, conditions));
        }
        return List.copyOf(ordered);
    }

    private static Candidate candidate(ReductionStrategies.Option option, String text, Conditions conditions) {
        return new Candidate(option.comparison(), text,
                new Evidence(conditions, option.requested(), option.strategy().number));
    }

    private static String recommendedReason(String reason, ReductionStrategies.Strategy strategy) {
        String grounded = SavingsReviewTools.groundedReason(reason);
        return SavingsReviewTools.DEFAULT_REASON.equals(grounded) ? strategy.description : grounded;
    }

    record Choice(ReductionStrategies.Strategy strategy, String reason) {}

    /** 모델이 추천 도구를 호출하지 않거나 오류가 나면 null을 반환하고, 호출자는 기본 순서를 쓴다. */
    Choice recommend(UUID reviewId, Plan plan, Conditions conditions, List<ReductionStrategies.Option> options) {
        var log = org.slf4j.LoggerFactory.getLogger(SavingsReviewAgent.class);
        try {
            var model = models.getIfAvailable();
            if (model == null) return null;
            var tool = new StrategyRecommendationTool(options.stream().map(ReductionStrategies.Option::strategy).toList());
            var callback = ToolCallbacks.from(tool)[0];
            var settings = ((ToolCallingChatOptions) model.getOptions()).mutate()
                    .toolCallbacks(List.of(callback)).build();
            var manager = ToolCallingManager.builder().build();
            List<Message> history = new ArrayList<>(List.of(
                    new SystemMessage("""
                            너는 자녀 목돈 저축 계획의 감액 상담 에이전트다. 보호자가 월 납입액을 줄였고, 서버가 두 가지 감액안을 계산했다.
                            가족의 투자성향·선호, 목표일까지 남은 기간, 두 안의 목표 부족액 차이와 펀드 비중을 함께 보고 더 맞는 안을 하나 고른다.
                            판단 기준:
                            - 목표일까지 기간이 짧으면 펀드 손실을 회복할 시간이 부족하다.
                            - 부족액 차이가 작으면 펀드 비중을 늘릴 이유가 적다.
                            - 안정 성향일수록 비율 유지안이 기본이고, 적극·공격 성향이고 기간이 충분하면 수익 보완안을 고려한다.
                            반드시 recommendStrategy 도구를 한 번 호출한다. reason은 보호자에게 보여줄 한국어 한두 문장이며 숫자를 쓰지 않는다.
                            금액은 서버 계산값이므로 다시 계산하지 않는다.
                            """),
                    new UserMessage(summary(plan, conditions, options))));
            for (int turn = 0; turn < 2 && tool.chosen == null; turn++) {
                var prompt = new Prompt(history, settings);
                var reply = model.call(prompt);
                if (tool.chosen == null && reply.hasToolCalls()) {
                    history = new ArrayList<>(manager.executeToolCalls(prompt, reply).conversationHistory());
                }
                if (tool.chosen == null) {
                    history.add(new UserMessage("recommendStrategy(strategyNo, reason) 도구를 지금 호출하세요. 일반 텍스트 답변은 반영되지 않습니다."));
                }
            }
            log.info("BE4 review {} strategy recommendation {}", reviewId,
                    tool.chosen == null ? "fallback" : tool.chosen.name());
            return tool.chosen == null ? null : new Choice(tool.chosen, tool.reason);
        } catch (RuntimeException failure) {
            log.warn("BE4 review {} strategy recommendation failed, using default order: {}", reviewId, failure.toString());
            return null;
        }
    }

    static String summary(Plan plan, Conditions conditions, List<ReductionStrategies.Option> options) {
        var profile = conditions.initialProfile();
        var first = options.getFirst().comparison();
        var text = new StringBuilder();
        text.append("투자성향: ").append(label(profile == null ? null : profile.investorType()))
                .append(" / 선호: ").append(label(profile == null ? null : profile.preferenceType())).append('\n')
                .append("목표 금액: ").append(won(plan.targetKrw())).append(", 목표일: ").append(plan.goalDate())
                .append(", 남은 납입: ").append(conditions.remainingPayments()).append("개월\n")
                .append("월 납입액: ").append(won(first.current().monthlyKrw())).append(" → ")
                .append(won(plan.budgetKrw())).append(" (보험료는 유지)\n");
        for (var option : options) {
            var c = option.comparison();
            var groups = ReductionStrategies.groupTotals(conditions, c.after());
            text.append(option.strategy().number).append("번 ").append(option.strategy().label).append(": ");
            groups.forEach((group, amount) -> text.append(group).append(' ').append(won(amount)).append(", "));
            text.append("목표일 예상액 ").append(won(c.proposed().expectedKrw()))
                    .append(", 목표 부족액 ").append(won(c.proposed().shortfallKrw())).append('\n');
        }
        return text.toString();
    }

    private static String won(long amount) {
        return String.format("%,d원", amount);
    }

    private static String label(String code) {
        if (code == null) return "확인 불가";
        return switch (code) {
            case "CONSERVATIVE" -> "안정형";
            case "MODERATE_CONSERVATIVE" -> "안정추구형";
            case "BALANCED_RISK" -> "위험중립형";
            case "GROWTH" -> "적극투자형";
            case "AGGRESSIVE" -> "공격투자형";
            case "STABILITY_FIRST" -> "안정 우선";
            case "FLEXIBILITY_FIRST" -> "유연성 우선";
            case "RETURN_FIRST" -> "수익 우선";
            case "LIQUIDITY_FIRST" -> "유동성 우선";
            case "BALANCED" -> "균형";
            default -> code;
        };
    }

    /** 모델이 호출하는 추천 도구. 서버가 계산한 전략 번호만 받는다. */
    public static final class StrategyRecommendationTool {
        private final List<ReductionStrategies.Strategy> available;
        private ReductionStrategies.Strategy chosen;
        private String reason;

        StrategyRecommendationTool(List<ReductionStrategies.Strategy> available) {
            this.available = List.copyOf(available);
        }

        @Tool(name = "recommendStrategy",
                description = "가족 상황에 더 맞는 감액안 번호(1: 비율 유지안, 2: 수익 보완안)와 보호자에게 보여줄 숫자 없는 한국어 이유를 전달한다.")
        public String recommendStrategy(int strategyNo, String reason) {
            var strategy = available.stream().filter(s -> s.number == strategyNo).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("제공된 감액안 번호 중 하나를 선택하세요."));
            if (chosen == null) {
                chosen = strategy;
                this.reason = reason;
            }
            return "추천이 반영되었습니다.";
        }

        ReductionStrategies.Strategy chosen() {
            return chosen;
        }
    }

    public static final class SavingsReviewTools {
        private final UUID reviewId;
        private final Plan plan;
        private final Planning planning;
        private final List<Candidate> options = new ArrayList<>();
        private final Set<Map<String, Long>> attempted = new HashSet<>();
        private List<Map<String, Long>> candidates = List.of();
        private int calls;
        private boolean lookedUp;
        private Conditions conditions;
        private Iterator<Map<String, Long>> firstAllocations;

        public SavingsReviewTools(UUID reviewId, Plan plan, Planning planning) {
            this.reviewId = reviewId;
            this.plan = plan;
            this.planning = planning;
        }

        @Tool(
                name = "findSavingsOptions",
                description = "현재 검토에 연결된 기존 가입상품 조건과 월 예산을 조회한다. 입력 인자가 없다.")
        public Map<String, Object> lookupCurrent() {
            return findSavingsOptions(reviewId, "DECREASE_EXISTING");
        }

        public Map<String, Object> findSavingsOptions(UUID reviewId, String mode) {
            if (!this.reviewId.equals(reviewId) || !"DECREASE_EXISTING".equals(mode) || lookedUp)
                throw new IllegalArgumentException("조회 범위 또는 순서 오류");
            conditions = planning.conditions(plan);
            firstAllocations = new ReductionAllocations(conditions, plan.budgetKrw());
            lookedUp = true;
            return Map.of(
                    "budgetKrw",
                    plan.budgetKrw(),
                    "targetKrw",
                    plan.targetKrw(),
                    "goalDate",
                    plan.goalDate(),
                    "conditions",
                    Map.of("items", conditions.items(), "remainingPayments", conditions.remainingPayments()));
        }

        // 목표일 이후 만기 상품에서 목표일 전 사용 가능한 상품으로 옮길 수 있는 한 단위의 후보.
        // 월 합계와 두 상품의 납입 단위를 보존한다. 예상액 자체는 BE3가 계산한다.
        List<Map<String, Long>> improvementCandidates() {
            Compared last = options.getLast().comparison();
            if (last.proposed().shortfallKrw() == 0) return List.of();
            List<Map<String, Long>> moves = new ArrayList<>();
            for (Item source : conditions.items()) {
                if (source.availableAtGoal() || source.stepKrw() <= 0 || "INSURANCE".equals(source.assetClass())) continue;
                for (Item target : conditions.items()) {
                    if (!target.availableAtGoal() || target.stepKrw() <= 0 || "INSURANCE".equals(target.assetClass())) continue;
                    Long from = last.after().get(source.itemId()),
                            to = last.after().get(target.itemId());
                    if (from == null
                            || to == null
                            || from < source.minimumKrw()
                            || to > target.currentKrw()) continue;
                    var a = java.math.BigInteger.valueOf(source.stepKrw());
                    var b = java.math.BigInteger.valueOf(target.stepKrw());
                    var unit = a.divide(a.gcd(b)).multiply(b);
                    long capacity = Math.min(from - source.minimumKrw(), target.currentKrw() - to);
                    if (unit.compareTo(java.math.BigInteger.valueOf(capacity)) > 0) continue;
                    var allocation = new TreeMap<>(last.after());
                    allocation.put(source.itemId(), from - unit.longValueExact());
                    allocation.put(target.itemId(), to + unit.longValueExact());
                    moves.add(allocation);
                }
            }
            return moves;
        }

        @Tool(
                name = "compareSavingsOptions",
                description = "검증할 후보 번호와 한국어 이유를 전달한다. 첫 비교는 서버 순위의 1순위 유효안을 검증한다.")
        public Object previewCurrent(int candidateId, String reason) {
            if (!lookedUp) throw new IllegalStateException("상품 조건을 먼저 조회해야 합니다.");
            if (calls == 0) {
                calls++;
                while (firstAllocations.hasNext()) {
                    var result = compareWithPartner(firstAllocations.next(),
                            "보험료를 유지하고 최초 목표 비율에 가장 가까운 배분을 비교했어요.");
                    if (result.isPresent()) return result.get();
                }
                return Map.of("valid", false);
            }

            if (candidateId < 1 || candidateId > candidates.size())
                return Map.of("error", "검증할 후보 번호를 선택해 주세요.");
            var result = compareSavingsOptions(reviewId, candidates.get(candidateId - 1), reason);
            return result.<Object>map(value -> value).orElse(Map.of("valid", false));
        }

        // Model prose is optional; numerical facts are always rendered from Compared, never model text.
        static final String DEFAULT_REASON = "상품 조건과 입력한 예산에 맞춰 비교한 조정안이에요.";

        static String groundedReason(String reason) {
            if (reason == null || reason.isBlank()) return DEFAULT_REASON;
            String text = java.util.Arrays.stream(reason.split("(?<=[.!?。])\\s+"))
                    .filter(sentence -> !sentence.matches("(?s).*\\d.*"))
                    .collect(java.util.stream.Collectors.joining(" ")).trim();
            return text.isBlank() ? DEFAULT_REASON : text;
        }

        public Optional<Compared> compareSavingsOptions(
                UUID reviewId, Map<String, Long> allocations, String reason) {
            if (!this.reviewId.equals(reviewId)
                    || !lookedUp
                    || calls >= 2
                    || (!options.isEmpty()
                            && options.getFirst().comparison().proposed().shortfallKrw() == 0))
                throw new IllegalStateException("비교 종료 또는 잘못된 검토");
            calls++;
            return compareWithPartner(allocations, reason);
        }

        private Optional<Compared> compareWithPartner(Map<String, Long> allocations, String reason) {
            if (allocations == null
                    || allocations.isEmpty()
                    || !attempted.add(Map.copyOf(allocations)))
                throw new IllegalArgumentException("다른 배분이 필요합니다.");
            var result = planning.compare(plan, allocations)
                    .filter(value -> value.proposed().monthlyKrw() == plan.budgetKrw());
            result.ifPresent(
                    value ->
                            options.add(
                                    new Candidate(
                                            value,
                                            groundedReason(reason),
                                            new Evidence(
                                                    conditions, Map.copyOf(allocations), calls))));
            return result;
        }
    }
}
