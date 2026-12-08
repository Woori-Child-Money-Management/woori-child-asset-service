package com.woori.childasset.planreview.adjustment;

import static com.woori.childasset.planreview.integration.ReviewPartners.*;

import java.util.*;

/**
 * 감액 시 성격이 다른 두 배분 전략을 서버가 계산한다. 금액·조건 검증은 모두 BE3 비교 결과를 따른다.
 *
 * <ul>
 *   <li>비율 유지안: 최초 투자성향 목표 비율에 가장 가까운 배분</li>
 *   <li>수익 보완안: 예적금을 먼저 줄이고 펀드는 최대한 유지하는 배분</li>
 * </ul>
 */
public final class ReductionStrategies {
    private static final Set<String> DEPOSITS = Set.of("CASH", "SAVINGS");
    private static final Set<String> FUNDS = Set.of("BOND_FUND", "EQUITY_FUND");
    private static final Set<String> GROWTH_TYPES = Set.of("GROWTH", "AGGRESSIVE");
    private static final int MAX_ATTEMPTS = 200;

    public enum Strategy {
        KEEP_RATIO(1, "비율 유지안", "처음 정한 투자성향 비율에 가깝게 줄인 배분이에요."),
        RETURN_SUPPORT(2, "수익 보완안", "예적금을 먼저 줄이고 펀드는 유지해, 수익으로 부족액을 보완하는 배분이에요.");

        public final int number;
        public final String label;
        public final String description;

        Strategy(int number, String label, String description) {
            this.number = number;
            this.label = label;
            this.description = description;
        }
    }

    public record Option(Strategy strategy, Compared comparison, Map<String, Long> requested) {}

    private ReductionStrategies() {}

    /** 계산 가능한 전략만 반환한다. 두 전략의 결과가 같으면 비율 유지안 하나만 반환한다. */
    public static List<Option> calculate(Plan plan, Conditions conditions, Planning planning) {
        var keep = firstValid(Strategy.KEEP_RATIO, plan, conditions, planning);
        var support = returnSupportConditions(conditions)
                .flatMap(adjusted -> firstValid(Strategy.RETURN_SUPPORT, plan, adjusted, planning));
        List<Option> options = new ArrayList<>();
        keep.ifPresent(options::add);
        support.filter(s -> keep.isEmpty() || !s.comparison().after().equals(keep.get().comparison().after()))
                .ifPresent(options::add);
        return List.copyOf(options);
    }

    /** 모델을 쓸 수 없을 때의 기본 순서. 적극·공격투자형은 수익 보완안을 먼저 보여준다. */
    public static Strategy defaultFor(Conditions conditions) {
        String type = conditions.initialProfile() == null ? null : conditions.initialProfile().investorType();
        return type != null && GROWTH_TYPES.contains(type) ? Strategy.RETURN_SUPPORT : Strategy.KEEP_RATIO;
    }

    /** 예적금·펀드·보험별 월 납입 합계. */
    public static Map<String, Long> groupTotals(Conditions conditions, Map<String, Long> amounts) {
        Map<String, Long> totals = new LinkedHashMap<>();
        totals.put("예적금", 0L);
        totals.put("펀드", 0L);
        totals.put("보험", 0L);
        for (Item item : conditions.items()) {
            long amount = amounts.getOrDefault(item.itemId(), item.currentKrw());
            String group = DEPOSITS.contains(item.assetClass()) ? "예적금"
                    : FUNDS.contains(item.assetClass()) ? "펀드" : "보험";
            totals.merge(group, amount, Long::sum);
        }
        return totals;
    }

    // 예적금 목표 비율을 0으로 두면 기존 배분 탐색이 예적금을 최저액까지 먼저 줄이고 펀드를 남긴다.
    static Optional<Conditions> returnSupportConditions(Conditions conditions) {
        var profile = conditions.initialProfile();
        if (profile == null || profile.targetWeightsPercent() == null) return Optional.empty();
        Map<String, Integer> weights = new TreeMap<>(profile.targetWeightsPercent());
        int fundWeight = 0;
        for (var entry : weights.entrySet()) {
            if (DEPOSITS.contains(entry.getKey())) entry.setValue(0);
            else if (FUNDS.contains(entry.getKey())) fundWeight += entry.getValue();
        }
        boolean hasFundItem = conditions.items().stream().anyMatch(item -> FUNDS.contains(item.assetClass()));
        if (fundWeight <= 0 || !hasFundItem) return Optional.empty();
        var adjusted = new InitialProfile(profile.investorType(), profile.preferenceType(), Map.copyOf(weights));
        return Optional.of(new Conditions(conditions.items(), conditions.remainingPayments(), adjusted));
    }

    private static Optional<Option> firstValid(
            Strategy strategy, Plan plan, Conditions conditions, Planning planning) {
        Iterator<Map<String, Long>> allocations;
        try {
            allocations = new ReductionAllocations(conditions, plan.budgetKrw());
        } catch (IllegalStateException invalidWeights) {
            return Optional.empty();
        }
        for (int attempt = 0; attempt < MAX_ATTEMPTS && allocations.hasNext(); attempt++) {
            var requested = allocations.next();
            if (requested.isEmpty()) continue;
            var result = planning.compare(plan, requested)
                    .filter(value -> value.proposed().monthlyKrw() == plan.budgetKrw());
            if (result.isPresent()) return Optional.of(new Option(strategy, result.get(), Map.copyOf(requested)));
        }
        return Optional.empty();
    }
}
