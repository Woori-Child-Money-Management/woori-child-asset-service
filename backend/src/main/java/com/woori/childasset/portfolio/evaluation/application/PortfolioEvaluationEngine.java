package com.woori.childasset.portfolio.evaluation.application;

import static com.woori.childasset.portfolio.evaluation.application.PortfolioEvaluationResult.ExclusionReason.AMOUNT_OVERFLOW;
import static com.woori.childasset.portfolio.evaluation.application.PortfolioEvaluationResult.ExclusionReason.INVALID_COMBINATION;
import static com.woori.childasset.portfolio.evaluation.application.PortfolioEvaluationResult.ExclusionReason.INVALID_FORECAST;
import static com.woori.childasset.portfolio.evaluation.application.PortfolioEvaluationResult.ExclusionReason.INVALID_PRODUCT_SCORES;

import com.woori.childasset.portfolio.combination.application.PortfolioCombinationResult;
import com.woori.childasset.portfolio.combination.application.PortfolioCombinationResult.Combination;
import com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceType;
import com.woori.childasset.portfolio.context.application.RecommendationContext.Target;
import com.woori.childasset.portfolio.evaluation.application.PortfolioEvaluationResult.EvaluatedPortfolio;
import com.woori.childasset.portfolio.evaluation.application.PortfolioEvaluationResult.Exclusion;
import com.woori.childasset.portfolio.evaluation.application.PortfolioEvaluationResult.ExclusionReason;
import com.woori.childasset.portfolio.evaluation.application.PortfolioEvaluationResult.RankedPortfolio;
import com.woori.childasset.portfolio.evaluation.application.PortfolioEvaluationResult.ScenarioAmounts;
import com.woori.childasset.portfolio.evaluation.application.PortfolioEvaluationResult.ScoreDetails;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationResult.Candidate;
import com.woori.childasset.portfolio.evaluation.application.ProductForecastCalculator.Forecast;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

@Component
public class PortfolioEvaluationEngine {
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final MathContext PRECISION = MathContext.DECIMAL128;
    private static final int SCORE_SCALE = 6;
    private static final int MAX_RECOMMENDATIONS = 3;
    private static final Comparator<Candidate> OPTION_ORDER = Comparator.comparing(Candidate::productCode)
            .thenComparing(Candidate::optionCode);
    private static final Comparator<EvaluatedPortfolio> SCORE_ORDER =
            Comparator.<EvaluatedPortfolio, BigDecimal>comparing(portfolio -> portfolio.scores().weightedScore())
                    .thenComparingLong(portfolio -> portfolio.amounts().pessimisticKrw())
                    .thenComparingLong(portfolio -> portfolio.amounts().baseKrw())
                    .reversed();

    public PortfolioEvaluationResult evaluate(PortfolioCombinationResult combinations, Target target,
                                              PreferenceType preference) {
        Objects.requireNonNull(preference, "Preference is required");
        if (target.targetAmountKrw() <= 0 || target.targetDate() == null) {
            throw new IllegalArgumentException("Target date and positive target amount are required");
        }
        var weights = Weights.forPreference(preference);
        var valid = new ArrayList<EvaluatedPortfolio>();
        var exclusions = new ArrayList<Exclusion>();
        var tiesWithoutComparableCost = new HashSet<TieGroup>();
        for (var combination : combinations.combinations()) {
            try {
                var portfolio = evaluateCombination(combination, target, weights);
                valid.add(portfolio);
                if (portfolio.comparableCostKrw() == null) {
                    tiesWithoutComparableCost.add(TieGroup.of(portfolio));
                }
            } catch (InvalidCombination invalid) {
                exclusions.add(new Exclusion(combination.candidateKey(), invalid.reason));
            } catch (ArithmeticException overflow) {
                exclusions.add(new Exclusion(combination.candidateKey(), AMOUNT_OVERFLOW));
            }
        }
        // Compare cost consistently across a full score-and-forecast tie group.
        valid.sort(SCORE_ORDER
                .thenComparingLong(portfolio -> tiesWithoutComparableCost.contains(TieGroup.of(portfolio))
                        ? 0L : Objects.requireNonNull(portfolio.comparableCostKrw()))
                .thenComparing(PortfolioEvaluationEngine::compareProductOptions)
                .thenComparing(portfolio -> portfolio.combination().candidateKey()));
        var ranked = new ArrayList<RankedPortfolio>();
        for (int index = 0; index < Math.min(MAX_RECOMMENDATIONS, valid.size()); index++) {
            ranked.add(new RankedPortfolio(index + 1, valid.get(index)));
        }
        return new PortfolioEvaluationResult(ranked, valid.size(), exclusions);
    }

    private static EvaluatedPortfolio evaluateCombination(Combination combination, Target target, Weights weights) {
        if (combination.items().isEmpty() || combination.monthlyPaymentKrw() <= 0 || combination.unallocatedKrw() < 0) {
            throw new InvalidCombination(INVALID_COMBINATION);
        }
        long monthlyPayment = 0;
        long flexibilityPayments = 0;
        BigDecimal weightedFlexibility = BigDecimal.ZERO;
        BigDecimal weightedLiquidity = BigDecimal.ZERO;
        long pessimistic = 0;
        long base = 0;
        long optimistic = 0;
        long cost = 0;
        boolean costComparable = true;
        for (var item : combination.items()) {
            long monthly = item.applicableMonthlyKrw();
            if (monthly <= 0 || item.productCode() == null || item.productCode().isBlank()
                    || item.optionCode() == null || item.optionCode().isBlank()) {
                throw new InvalidCombination(INVALID_COMBINATION);
            }
            var forecast = item.forecast();
            if (!validForecast(forecast, target.targetDate())) {
                throw new InvalidCombination(INVALID_FORECAST);
            }
            var scores = item.scores();
            if (scores == null || !validScore(scores.liquidity())
                    || (scores.flexibility() != null && !validScore(scores.flexibility()))) {
                throw new InvalidCombination(INVALID_PRODUCT_SCORES);
            }
            monthlyPayment = Math.addExact(monthlyPayment, monthly);
            var monthlyAmount = BigDecimal.valueOf(monthly);
            weightedLiquidity = weightedLiquidity.add(scores.liquidity().multiply(monthlyAmount));
            if (scores.flexibility() != null) {
                flexibilityPayments = Math.addExact(flexibilityPayments, monthly);
                weightedFlexibility = weightedFlexibility.add(scores.flexibility().multiply(monthlyAmount));
            }
            pessimistic = Math.addExact(pessimistic, forecast.pessimisticNetKrw());
            base = Math.addExact(base, forecast.baseNetKrw());
            optimistic = Math.addExact(optimistic, forecast.optimisticNetKrw());
            if (forecast.comparableCostKrw() == null) {
                costComparable = false;
            }
        }
        if (monthlyPayment != combination.monthlyPaymentKrw()) {
            throw new InvalidCombination(INVALID_COMBINATION);
        }
        if (costComparable) {
            for (var item : combination.items()) {
                cost = Math.addExact(cost, Objects.requireNonNull(item.forecast().comparableCostKrw()));
            }
        }
        long targetAmount = target.targetAmountKrw();
        BigDecimal achievement = percent(base, targetAmount);
        BigDecimal goalScore = achievement.min(HUNDRED);
        BigDecimal stability = percent(pessimistic, targetAmount).min(HUNDRED);
        BigDecimal flexibility = flexibilityPayments == 0 ? null
                : weightedFlexibility.divide(BigDecimal.valueOf(flexibilityPayments), PRECISION);
        BigDecimal liquidity = weightedLiquidity.divide(BigDecimal.valueOf(monthlyPayment), PRECISION);
        var scores = new ScoreDetails(rounded(goalScore), rounded(stability),
                flexibility == null ? null : rounded(flexibility), rounded(liquidity),
                rounded(weights.weightedScore(goalScore, stability, flexibility, liquidity)));
        return new EvaluatedPortfolio(combination, new ScenarioAmounts(pessimistic, base, optimistic),
                rounded(achievement), Math.max(0, targetAmount - base), Math.max(0, base - targetAmount),
                scores, costComparable ? cost : null);
    }

    private static boolean validForecast(@Nullable Forecast forecast, LocalDate targetDate) {
        return forecast != null && forecast.principalKrw() > 0 && forecast.pessimisticNetKrw() >= 0
                && forecast.pessimisticNetKrw() <= forecast.baseNetKrw()
                && forecast.baseNetKrw() <= forecast.optimisticNetKrw()
                && forecast.availableOn() != null && !forecast.availableOn().isAfter(targetDate)
                && forecast.calculationVersion() != null && !forecast.calculationVersion().isBlank()
                && (forecast.comparableCostKrw() == null || forecast.comparableCostKrw() >= 0);
    }

    private static boolean validScore(@Nullable BigDecimal value) {
        return value != null && value.signum() >= 0 && value.compareTo(HUNDRED) <= 0;
    }

    private static int compareProductOptions(EvaluatedPortfolio left, EvaluatedPortfolio right) {
        var leftItems = left.combination().items().stream().sorted(OPTION_ORDER).toArray(Candidate[]::new);
        var rightItems = right.combination().items().stream().sorted(OPTION_ORDER).toArray(Candidate[]::new);
        return Arrays.compare(leftItems, rightItems, OPTION_ORDER);
    }

    private static BigDecimal percent(long value, long total) {
        return BigDecimal.valueOf(value).multiply(HUNDRED).divide(BigDecimal.valueOf(total), PRECISION);
    }

    private static BigDecimal rounded(BigDecimal value) {
        return value.setScale(SCORE_SCALE, RoundingMode.HALF_UP);
    }

    private record TieGroup(BigDecimal score, long pessimistic, long base) {
        static TieGroup of(EvaluatedPortfolio portfolio) {
            return new TieGroup(portfolio.scores().weightedScore(),
                    portfolio.amounts().pessimisticKrw(), portfolio.amounts().baseKrw());
        }
    }

    public static Map<String, Integer> scoringWeights(PreferenceType preference, boolean flexibilityApplicable) {
        var weights = Weights.forPreference(preference);
        return Map.of("G", weights.goal(), "S", weights.stability(),
                "F", flexibilityApplicable ? weights.flexibility() : 0, "L", weights.liquidity());
    }

    private record Weights(int goal, int stability, int flexibility, int liquidity) {
        static Weights forPreference(PreferenceType preference) {
            return switch (preference) {
                case STABILITY_FIRST -> new Weights(30, 40, 15, 15);
                case FLEXIBILITY_FIRST -> new Weights(30, 15, 40, 15);
                case RETURN_FIRST -> new Weights(55, 15, 15, 15);
                case LIQUIDITY_FIRST -> new Weights(30, 15, 15, 40);
                case BALANCED -> new Weights(25, 25, 25, 25);
            };
        }

        BigDecimal weightedScore(BigDecimal goalScore, BigDecimal stabilityScore, @Nullable BigDecimal flexibilityScore,
                                 BigDecimal liquidityScore) {
            BigDecimal total = goalScore.multiply(BigDecimal.valueOf(goal))
                    .add(stabilityScore.multiply(BigDecimal.valueOf(stability)))
                    .add(liquidityScore.multiply(BigDecimal.valueOf(liquidity)));
            int appliedWeight = goal + stability + liquidity;
            if (flexibilityScore != null) {
                total = total.add(flexibilityScore.multiply(BigDecimal.valueOf(flexibility)));
                appliedWeight += flexibility;
            }
            return total.divide(BigDecimal.valueOf(appliedWeight), PRECISION);
        }
    }

    private static class InvalidCombination extends RuntimeException {
        private final ExclusionReason reason;

        InvalidCombination(ExclusionReason reason) {
            super(reason.name());
            this.reason = reason;
        }
    }
}
