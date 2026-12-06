package com.woori.childasset.planreview.adjustment;

import com.woori.childasset.planreview.integration.ReviewPartners.Conditions;
import com.woori.childasset.planreview.integration.ReviewPartners.Item;

import java.util.*;

/** 보험료를 고정한 뒤, 최초 목표 비율과의 편차가 작은 감액 배분부터 반환한다. */
final class ReductionAllocations implements Iterator<Map<String, Long>> {
    private record Range(long[] min, long[] max, long distance, long width) {}

    private final List<Item> items;
    private final long[] steps;
    private final int[] groups;
    private final long[] targets;
    private final long budget;
    private final long nonInsuranceBudget;
    private final long totalWeight;
    private final PriorityQueue<Range> pending = new PriorityQueue<>(
            Comparator.comparingLong(Range::distance).thenComparingLong(Range::width));

    ReductionAllocations(Conditions conditions, long budget) {
        items = conditions.items();
        this.budget = budget;
        steps = new long[items.size()];
        groups = new int[items.size()];

        var weights = new TreeMap<>(conditions.initialProfile().targetWeightsPercent());
        weights.remove("INSURANCE");
        long insurance = 0;
        long current = 0;
        for (Item item : items) {
            current += item.currentKrw();
            if ("INSURANCE".equals(item.assetClass())) insurance += item.currentKrw();
            else weights.putIfAbsent(item.assetClass(), 0);
        }
        nonInsuranceBudget = budget - insurance;
        totalWeight = weights.values().stream().mapToLong(Integer::longValue).sum();
        targets = new long[weights.size()];
        if (nonInsuranceBudget < 0 || budget >= current) return;
        if (nonInsuranceBudget > 0 && totalWeight <= 0)
            throw new IllegalStateException("보험 외 최초 추천 비율을 확인해 주세요.");

        var groupNames = new ArrayList<>(weights.keySet());
        for (int i = 0; i < targets.length; i++)
            targets[i] = nonInsuranceBudget * weights.get(groupNames.get(i));

        var min = new long[items.size()];
        var max = new long[items.size()];
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            groups[i] = groupNames.indexOf(item.assetClass());
            long room = Math.max(0, item.currentKrw() - item.minimumKrw());
            long step = groups[i] < 0 ? 0 : item.stepKrw();
            steps[i] = Math.max(1, step);
            max[i] = item.currentKrw();
            min[i] = step <= 0 ? max[i] : max[i] - room / step * step;
        }
        enqueue(min, max);
    }

    @Override
    public boolean hasNext() {
        while (!pending.isEmpty()) {
            Range range = pending.peek();
            if (range.width() == 0) return true;

            pending.remove();
            int split = 0;
            long largest = 0;
            for (int i = 0; i < steps.length; i++) {
                long units = (range.max()[i] - range.min()[i]) / steps[i];
                if (units > largest) {
                    largest = units;
                    split = i;
                }
            }

            long midpoint = range.min()[split] + (largest / 2) * steps[split];
            if (midpoint == range.max()[split]) midpoint -= steps[split];
            var lowerMax = range.max().clone();
            lowerMax[split] = midpoint;
            var upperMin = range.min().clone();
            upperMin[split] = midpoint + steps[split];
            enqueue(range.min().clone(), lowerMax);
            enqueue(upperMin, range.max().clone());
        }
        return false;
    }

    @Override
    public Map<String, Long> next() {
        if (!hasNext()) throw new NoSuchElementException();
        var amounts = pending.remove().min();
        Map<String, Long> changes = new TreeMap<>();
        for (int i = 0; i < items.size(); i++) {
            if (amounts[i] != items.get(i).currentKrw())
                changes.put(items.get(i).itemId(), amounts[i]);
        }
        return changes;
    }

    // 합계로 각 범위를 조이고, 그 범위에서 가능한 최소 비율 편차로 정렬한다.
    // 금액이 모두 확정된 범위에서는 이 하한이 실제 편차와 같아진다.
    private void enqueue(long[] min, long[] max) {
        long minTotal = Arrays.stream(min).sum();
        long maxTotal = Arrays.stream(max).sum();
        if (budget < minTotal || budget > maxTotal) return;

        var groupMin = new long[targets.length];
        var groupMax = new long[targets.length];
        long width = 0;
        long commonStep = 0;
        long tightenedMinTotal = 0;
        long tightenedMaxTotal = 0;
        for (int i = 0; i < min.length; i++) {
            long needed = Math.max(0, budget - (maxTotal - max[i]) - min[i]);
            long excess = Math.max(0, (minTotal - min[i]) + max[i] - budget);
            min[i] += Math.ceilDiv(needed, steps[i]) * steps[i];
            max[i] -= Math.ceilDiv(excess, steps[i]) * steps[i];
            if (min[i] > max[i]) return;
            tightenedMinTotal += min[i];
            tightenedMaxTotal += max[i];
            width += max[i] - min[i];
            if (max[i] > min[i]) commonStep = gcd(commonStep, steps[i]);

            int group = groups[i];
            if (group >= 0) {
                groupMin[group] += min[i];
                groupMax[group] += max[i];
            }
        }
        if (budget < tightenedMinTotal || budget > tightenedMaxTotal
                || (commonStep > 0 && (budget - tightenedMinTotal) % commonStep != 0)) return;

        long minimumNonInsurance = tightenedMinTotal - (budget - nonInsuranceBudget);
        long maximumNonInsurance = tightenedMaxTotal - (budget - nonInsuranceBudget);
        long deficit = 0;
        long excess = 0;
        for (int i = 0; i < targets.length; i++) {
            long lower = Math.max(groupMin[i], nonInsuranceBudget - (maximumNonInsurance - groupMax[i]));
            long upper = Math.min(groupMax[i], nonInsuranceBudget - (minimumNonInsurance - groupMin[i]));
            deficit += Math.max(0, targets[i] - upper * totalWeight);
            excess += Math.max(0, lower * totalWeight - targets[i]);
        }
        pending.add(new Range(min, max, Math.max(deficit, excess), width));
    }

    private static long gcd(long left, long right) {
        while (right != 0) {
            long remainder = left % right;
            left = right;
            right = remainder;
        }
        return left;
    }
}
