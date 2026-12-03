package com.woori.childasset.portfolio.evaluation.application;

import static com.woori.childasset.portfolio.product.application.EffectiveProductConditions.State.NOT_APPLICABLE;

import com.woori.childasset.portfolio.product.application.EffectiveProductConditions;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

@Service
public class ProductSimulationService implements ProductForecastCalculator {
    private static final MathContext PRECISION = MathContext.DECIMAL128;
    private static final BigDecimal TWELVE = BigDecimal.valueOf(12);
    private static final String VERSION = "F06_V1";

    @Override
    public Outcome calculate(Input input) {
        try {
            require(input.monthlyKrw() > 0 && input.calculationMonths() > 0
                    && input.targetDate().isAfter(input.businessDate()), "SIMULATION_INPUT");
            return switch (input.assetClass()) {
                case CASH -> cash(input);
                case SAVINGS -> savings(input);
                case BOND_FUND, EQUITY_FUND -> fund(input);
                case INSURANCE -> insurance(input);
            };
        } catch (InvalidConditions invalid) {
            return new Unavailable(invalid.getMessage());
        } catch (ArithmeticException | DateTimeException | NumberFormatException invalid) {
            return new Unavailable("INVALID_AMOUNT_OR_DATE");
        }
    }

    private static Forecast cash(Input input) {
        LocalDate availableOn = payoutDate(input);
        var conditions = input.conditions();
        var tiers = balanceTiers(conditions.value("balance_rate_tiers"));
        BigDecimal fallbackRate = conditions.value("base_annual_rate") instanceof Number value ? decimal(value)
                : conditions.value("base_rate") instanceof Number value ? decimal(value) : null;
        require(fallbackRate == null || fallbackRate.signum() >= 0, "CASH_RATE");
        BigDecimal interest = BigDecimal.ZERO;
        long principal = principal(input);
        for (int month = 0; month < input.calculationMonths(); month++) {
            long balance = input.monthlyKrw() * (month + 1L);
            long lower = 0;
            BigDecimal annualInterest = BigDecimal.ZERO;
            for (var tier : tiers) {
                if (balance <= lower) {
                    break;
                }
                long upper = Math.min(balance, tier.upToKrw());
                annualInterest = annualInterest.add(BigDecimal.valueOf(upper - lower).multiply(tier.annualRate(), PRECISION));
                lower = upper;
            }
            if (lower < balance) {
                require(fallbackRate != null, "CASH_RATE_UNAVAILABLE");
                annualInterest = annualInterest.add(BigDecimal.valueOf(balance - lower).multiply(fallbackRate, PRECISION));
            }
            interest = interest.add(annualInterest.divide(TWELVE, PRECISION), PRECISION);
        }
        return fixed(principal, interest, availableOn);
    }

    private static List<RateTier> balanceTiers(@Nullable Object raw) {
        if (raw == null) {
            return List.of();
        }
        require(raw instanceof List<?>, "CASH_RATE_TIERS");
        var tiers = new ArrayList<RateTier>();
        long lower = 0;
        for (Object value : (List<?>) raw) {
            if (!(value instanceof Map<?, ?> tier) || !(tier.get("annualRate") instanceof Number rate)) {
                throw new InvalidConditions("CASH_RATE_TIERS");
            }
            Object limit = tier.get("upToKrw");
            require(limit == null || limit instanceof Number, "CASH_RATE_TIERS");
            long upper = limit == null ? Long.MAX_VALUE : decimal((Number) limit).longValueExact();
            BigDecimal annualRate = decimal(rate);
            require(upper > lower && annualRate.signum() >= 0, "CASH_RATE_TIERS");
            tiers.add(new RateTier(upper, annualRate));
            lower = upper;
        }
        return tiers;
    }

    private static Forecast savings(Input input) {
        LocalDate availableOn = payoutDate(input);
        BigDecimal rate = requiredNumber(input.conditions(), "base_annual_rate", "SAVINGS_RATE_UNAVAILABLE");
        require(rate.signum() >= 0, "SAVINGS_RATE");
        BigDecimal months = BigDecimal.valueOf(input.calculationMonths());
        BigDecimal interest = BigDecimal.valueOf(input.monthlyKrw()).multiply(rate, PRECISION)
                .multiply(months, PRECISION).multiply(months.add(BigDecimal.ONE), PRECISION)
                .divide(BigDecimal.valueOf(24), PRECISION);
        return fixed(principal(input), interest, availableOn);
    }

    private static Forecast fixed(long principal, BigDecimal interest, LocalDate availableOn) {
        long amount = won(BigDecimal.valueOf(principal).add(interest));
        return new Forecast(principal, amount, amount, amount, null, availableOn, 0L, VERSION);
    }

    private static Forecast fund(Input input) {
        var conditions = input.conditions();
        var rates = conditions.fundReturns();
        if (rates == null || !"ANNUAL_EFFECTIVE".equals(rates.returnBasis()) || rates.asOf() == null
                || rates.asOf().isAfter(input.businessDate()) || rates.policyVersion() == null
                || rates.policyVersion().isBlank() || rates.source() == null || rates.source().isBlank()) {
            throw new InvalidConditions("FUND_RETURNS_UNAVAILABLE");
        }
        require(rates.pessimistic().compareTo(BigDecimal.ONE.negate()) > 0
                && rates.pessimistic().compareTo(rates.base()) <= 0
                && rates.base().compareTo(rates.optimistic()) <= 0, "FUND_RETURNS");
        BigDecimal front = fee(conditions, "front_end_fee");
        BigDecimal back = fee(conditions, "back_end_fee");
        if (conditions.value("redemption_fee_rule") instanceof Map<?, ?> rule
                && Boolean.TRUE.equals(rule.get("penalty"))) {
            throw new InvalidConditions("FUND_REDEMPTION_RULE_UNSUPPORTED");
        }
        BigDecimal annual = rates.feeIncluded() ? BigDecimal.ZERO : fee(conditions, "total_expense_ratio");
        var end = input.businessDate().plusMonths(input.calculationMonths());
        var lastContribution = input.businessDate().plusMonths(input.calculationMonths() - 1L);
        int settlement = settlementDays(conditions);
        var lastPayableDay = input.targetDate();
        while (settlement > 0 && !weekday(lastPayableDay)) {
            lastPayableDay = lastPayableDay.minusDays(1);
        }
        var deadline = shiftBusinessDays(lastPayableDay, -settlement);
        var redemption = deadline.isBefore(end) ? deadline : end;
        require(!redemption.isBefore(lastContribution), "PAYOUT_AFTER_TARGET");
        var availableOn = shiftBusinessDays(redemption, settlement);
        require(!availableOn.isAfter(input.targetDate()), "PAYOUT_AFTER_TARGET");
        double lastMonth = (double) ChronoUnit.DAYS.between(lastContribution, redemption)
                / ChronoUnit.DAYS.between(lastContribution, end);
        long principal = principal(input);
        var pessimistic = fundScenario(input, rates.pessimistic(), front, back, annual, lastMonth);
        var base = fundScenario(input, rates.base(), front, back, annual, lastMonth);
        var optimistic = fundScenario(input, rates.optimistic(), front, back, annual, lastMonth);
        return new Forecast(principal, won(pessimistic.received()), won(base.received()), won(optimistic.received()),
                null, availableOn, rates.feeIncluded() ? null : won(base.cost()),
                VERSION + "/" + rates.policyVersion());
    }

    private static FundScenario fundScenario(Input input, BigDecimal rate, BigDecimal front, BigDecimal back,
                                             BigDecimal annual, double lastMonth) {
        BigDecimal contribution = BigDecimal.valueOf(input.monthlyKrw());
        BigDecimal contributionFee = contribution.multiply(front, PRECISION);
        BigDecimal purchased = contribution.subtract(contributionFee, PRECISION);
        BigDecimal balance = BigDecimal.ZERO;
        BigDecimal cost = contributionFee.multiply(BigDecimal.valueOf(input.calculationMonths()), PRECISION);
        BigDecimal growth = factor(BigDecimal.ONE.add(rate), 1.0 / 12);
        BigDecimal costFactor = factor(BigDecimal.ONE.subtract(annual), 1.0 / 12);
        for (int month = 0; month < input.calculationMonths(); month++) {
            boolean partial = month == input.calculationMonths() - 1 && lastMonth != 1;
            BigDecimal monthGrowth = partial ? factor(BigDecimal.ONE.add(rate), lastMonth / 12) : growth;
            BigDecimal monthCost = partial ? factor(BigDecimal.ONE.subtract(annual), lastMonth / 12) : costFactor;
            BigDecimal gross = balance.add(purchased, PRECISION).multiply(monthGrowth, PRECISION);
            balance = gross.multiply(monthCost, PRECISION);
            cost = cost.add(gross.subtract(balance), PRECISION);
        }
        BigDecimal exit = balance.multiply(back, PRECISION);
        return new FundScenario(balance.subtract(exit), cost.add(exit, PRECISION));
    }

    private static BigDecimal factor(BigDecimal base, double exponent) {
        double factor = Math.pow(base.doubleValue(), exponent);
        require(Double.isFinite(factor) && factor > 0, "FUND_FACTOR");
        return BigDecimal.valueOf(factor);
    }

    private static Forecast insurance(Input input) {
        var quote = input.refundQuote();
        if (quote == null || !input.optionId().equals(quote.optionId())
                || !Objects.equals(quote.monthlyPremiumKrw(), input.monthlyKrw())
                || !Objects.equals(quote.contractTermMonths(), (long) input.calculationMonths())
                || quote.premiumTermMonths() == null || quote.premiumTermMonths() <= 0
                || quote.premiumTermMonths() > input.calculationMonths()
                || !input.businessDate().equals(quote.contractStartDate()) || quote.asOf() == null
                || quote.asOf().isAfter(input.businessDate())
                || !input.businessDate().plusMonths(input.calculationMonths()).equals(quote.maturityDate())) {
            throw new InvalidConditions("INSURANCE_QUOTE_MISMATCH");
        }
        var projection = InsuranceRefundEvaluation.project(quote, input.targetDate(), input.monthlyKrw(),
                quote.premiumTermMonths().intValue());
        if (projection == null) {
            throw new InvalidConditions("INSURANCE_PAYOUT_UNAVAILABLE");
        }
        var amounts = projection.amounts();
        return new Forecast(projection.principal(), amounts.guaranteed(), amounts.base(), amounts.optimistic(),
                annualIrr(projection, input.monthlyKrw()), amounts.availableOn(), null, VERSION + "/" + quote.quoteVersion());
    }

    private static BigDecimal annualIrr(InsuranceRefundEvaluation.Projection projection, long premium) {
        var dates = projection.dueDates();
        var payouts = projection.amounts().guaranteedPayouts();
        LocalDate first = dates.getFirst();
        LocalDate last = payouts.stream().filter(payout -> payout.amount() > 0)
                .map(InsuranceRefundEvaluation.Payout::date).max(LocalDate::compareTo).orElse(first);
        require(last.isAfter(first), "INSURANCE_IRR_UNAVAILABLE");
        double low = -64;
        double high = 64;
        require(discountedBalance(projection, premium, low, last) > 0
                && discountedBalance(projection, premium, high, first) < 0, "INSURANCE_IRR_UNAVAILABLE");
        for (int iteration = 0; iteration < 100; iteration++) {
            double middle = (low + high) / 2;
            double balance = discountedBalance(projection, premium, middle, middle < 0 ? last : first);
            if (balance == 0) {
                return BigDecimal.valueOf(Math.expm1(middle));
            }
            if (balance > 0) {
                low = middle;
            } else {
                high = middle;
            }
        }
        return BigDecimal.valueOf(Math.expm1((low + high) / 2));
    }

    private static double discountedBalance(InsuranceRefundEvaluation.Projection projection, long premium,
                                            double logRate, LocalDate anchor) {
        double balance = 0;
        for (var due : projection.dueDates()) {
            balance -= premium * Math.exp(-logRate * ChronoUnit.DAYS.between(anchor, due) / 365.0);
        }
        for (var payout : projection.amounts().guaranteedPayouts()) {
            if (payout.amount() > 0) {
                balance += payout.amount() * Math.exp(-logRate * ChronoUnit.DAYS.between(anchor, payout.date()) / 365.0);
            }
        }
        return balance;
    }

    private static long principal(Input input) {
        return Math.multiplyExact(input.monthlyKrw(), input.calculationMonths());
    }

    private static LocalDate payoutDate(Input input) {
        var payout = shiftBusinessDays(input.businessDate().plusMonths(input.calculationMonths()),
                settlementDays(input.conditions()));
        require(!payout.isAfter(input.targetDate()), "PAYOUT_AFTER_TARGET");
        return payout;
    }

    private static int settlementDays(EffectiveProductConditions conditions) {
        if (conditions.field("settlement_days").state() == NOT_APPLICABLE) {
            return 0;
        }
        int days = requiredNumber(conditions, "settlement_days", "SETTLEMENT_UNAVAILABLE").intValueExact();
        require(days >= 0, "SETTLEMENT_UNAVAILABLE");
        return days;
    }

    private static LocalDate shiftBusinessDays(LocalDate date, int days) {
        int direction = Integer.signum(days);
        int remaining = Math.abs(days);
        while (remaining > 0 && !weekday(date)) {
            date = date.plusDays(direction);
            if (weekday(date)) {
                remaining--;
            }
        }
        date = date.plusWeeks((long) direction * (remaining / 5));
        remaining %= 5;
        while (remaining > 0) {
            date = date.plusDays(direction);
            if (weekday(date)) {
                remaining--;
            }
        }
        return date;
    }

    private static boolean weekday(LocalDate date) {
        return date.getDayOfWeek() != DayOfWeek.SATURDAY && date.getDayOfWeek() != DayOfWeek.SUNDAY;
    }

    private static BigDecimal fee(EffectiveProductConditions conditions, String key) {
        if (conditions.field(key).state() == NOT_APPLICABLE) {
            return BigDecimal.ZERO;
        }
        BigDecimal fee = requiredNumber(conditions, key, "FUND_FEE_UNAVAILABLE: " + key);
        require(fee.signum() >= 0 && fee.compareTo(BigDecimal.ONE) < 0, "FUND_FEE: " + key);
        return fee;
    }

    private static BigDecimal requiredNumber(EffectiveProductConditions conditions, String key, String reason) {
        if (conditions.value(key) instanceof Number number) {
            return decimal(number);
        }
        throw new InvalidConditions(reason);
    }

    private static BigDecimal decimal(Number value) {
        return new BigDecimal(value.toString());
    }

    private static long won(BigDecimal value) {
        return value.setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    private static void require(boolean valid, String reason) {
        if (!valid) {
            throw new InvalidConditions(reason);
        }
    }

    private record RateTier(long upToKrw, BigDecimal annualRate) {}

    private record FundScenario(BigDecimal received, BigDecimal cost) {}

    private static class InvalidConditions extends RuntimeException {
        InvalidConditions(String reason) {
            super(reason);
        }
    }
}
