package com.woori.childasset.portfolio.evaluation.application;

import com.woori.childasset.portfolio.product.application.ProductSnapshot.RefundQuote;
import com.woori.childasset.portfolio.product.application.ProductSnapshot.RefundValue;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

record InsuranceRefundEvaluation(long principal, long guaranteedNet, long baseNet, long optimisticNet,
                                 BigDecimal earlyRatio,
                                 boolean earlyLoss, RefundQuote quote) {
    static @Nullable InsuranceRefundEvaluation evaluate(RefundQuote quote, LocalDate target, long premium, int payments) {
        var projection = project(quote, target, premium, payments);
        if (projection == null || projection.amounts().guaranteed() < projection.principal()) {
            return null;
        }
        var dueDates = projection.dueDates();
        var amounts = projection.amounts();

        BigDecimal minimumRatio = null;
        for (long month : new long[]{12, 36, 60}) {
            var date = quote.contractStartDate().plusMonths(month);
            var surrender = quote.refundValues().stream()
                    .filter(value -> "SURRENDER".equals(value.payoutType())
                            && "PESSIMISTIC".equals(value.scenario()) && Boolean.TRUE.equals(value.guaranteed())
                            && Long.valueOf(month).equals(value.elapsedMonths()) && date.equals(value.refundDate()))
                    .toList();
            if (surrender.size() != 1) {
                return null;
            }
            long paid = Math.multiplyExact(premium, dueDates.stream().filter(due -> !due.isAfter(date)).count());
            long net = net(surrender.getFirst());
            if (paid <= 0 || net < 0) {
                return null;
            }
            var ratio = BigDecimal.valueOf(net).divide(BigDecimal.valueOf(paid), MathContext.DECIMAL128);
            minimumRatio = minimumRatio == null ? ratio : minimumRatio.min(ratio);
        }
        return new InsuranceRefundEvaluation(projection.principal(), amounts.guaranteed(), amounts.base(),
                amounts.optimistic(), minimumRatio,
                minimumRatio.compareTo(BigDecimal.ONE) < 0, quote);
    }

    static @Nullable Projection project(RefundQuote quote, LocalDate target, long premium, int payments) {
        List<LocalDate> dates = dueDates(quote, premium, payments);
        if (dates.isEmpty() || dates.getLast().isAfter(target)) {
            return null;
        }
        long principal = Math.multiplyExact(premium, payments);
        var amounts = targetNet(quote, target, dates.getLast());
        if (amounts == null || (quote.maturityDate().isAfter(target) && amounts.guaranteed() < principal)) {
            return null;
        }
        return new Projection(principal, dates, amounts);
    }

    private static List<LocalDate> dueDates(RefundQuote quote, long premium, int payments) {
        if (!(quote.premiumSchedule() instanceof List<?> schedule) || schedule.size() != payments) {
            return List.of();
        }
        var dates = new ArrayList<LocalDate>();
        LocalDate previous = quote.contractStartDate();
        for (Object entry : schedule) {
            if (!(entry instanceof Map<?, ?> item) || !(item.get("amountKrw") instanceof Number amount)
                    || BigDecimal.valueOf(premium).compareTo(new BigDecimal(amount.toString())) != 0
                    || !(item.get("dueDate") instanceof String dueDate)) {
                return List.of();
            }
            LocalDate date = LocalDate.parse(dueDate);
            if ((dates.isEmpty() ? date.isBefore(previous) : !date.isAfter(previous))
                    || date.isAfter(quote.maturityDate())) {
                return List.of();
            }
            dates.add(date);
            previous = date;
        }
        return dates;
    }

    private static @Nullable TargetAmounts targetNet(RefundQuote quote, LocalDate target, LocalDate lastPremiumDate) {
        boolean matured = !quote.maturityDate().isAfter(target);
        var selected = quote.refundValues().stream().filter(value -> matured
                ? "MATURITY".equals(value.payoutType()) && quote.maturityDate().equals(value.refundDate())
                : "SURRENDER".equals(value.payoutType()) && target.equals(value.refundDate())).toList();
        var payouts = new java.util.HashMap<String, java.util.Map<String, Long>>();
        var guaranteedPayouts = new ArrayList<Payout>();
        LocalDate availableOn = lastPremiumDate;
        for (var value : selected) {
            if (value.availableOn() == null || value.availableOn().isAfter(target)
                    || value.availableOn().isBefore(value.refundDate())
                    || value.availableOn().isBefore(lastPremiumDate)
                    || ("PESSIMISTIC".equals(value.scenario()) && !Boolean.TRUE.equals(value.guaranteed()))
                    || value.payoutKey() == null) {
                return null;
            }
            long net = net(value);
            if (net < 0 || payouts.computeIfAbsent(value.payoutKey(), key -> new java.util.HashMap<>())
                    .putIfAbsent(value.scenario(), net) != null) {
                return null;
            }
            if ("PESSIMISTIC".equals(value.scenario())) {
                guaranteedPayouts.add(new Payout(value.availableOn(), net));
            }
            if (value.availableOn().isAfter(availableOn)) {
                availableOn = value.availableOn();
            }
        }
        long guaranteedTotal = 0;
        long baseTotal = 0;
        long optimisticTotal = 0;
        for (var scenarios : payouts.values()) {
            Long guaranteed = scenarios.get("PESSIMISTIC");
            Long base = scenarios.get("BASE");
            Long optimistic = scenarios.get("OPTIMISTIC");
            if (guaranteed == null || base == null || optimistic == null || guaranteed > base || base > optimistic) {
                return null;
            }
            guaranteedTotal = Math.addExact(guaranteedTotal, guaranteed);
            baseTotal = Math.addExact(baseTotal, base);
            optimisticTotal = Math.addExact(optimisticTotal, optimistic);
        }
        return payouts.isEmpty() ? null : new TargetAmounts(guaranteedTotal, baseTotal, optimisticTotal,
                availableOn, List.copyOf(guaranteedPayouts));
    }

    record Projection(long principal, List<LocalDate> dueDates, TargetAmounts amounts) {}

    record TargetAmounts(long guaranteed, long base, long optimistic, LocalDate availableOn,
                         List<Payout> guaranteedPayouts) {}

    record Payout(LocalDate date, long amount) {}

    private static long net(RefundValue value) {
        if (value.refundAmountKrw() == null || value.feeIncluded() == null) {
            return -1;
        }
        Long fee = Boolean.TRUE.equals(value.feeIncluded()) ? Long.valueOf(0) : value.remainingFeeKrw();
        if (fee == null || fee < 0) {
            return -1;
        }
        return Math.subtractExact(value.refundAmountKrw(), fee);
    }
}
