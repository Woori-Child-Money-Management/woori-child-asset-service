package com.woori.childasset.portfolio.evaluation.application;

import static com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceType.BALANCED;
import static com.woori.childasset.portfolio.context.application.RecommendationContext.BudgetComparison.WITHIN_AVAILABLE;
import static org.assertj.core.api.Assertions.assertThat;

import com.woori.childasset.portfolio.combination.application.PortfolioCombinationResult;
import com.woori.childasset.portfolio.combination.application.PortfolioCombinationResult.Combination;
import com.woori.childasset.portfolio.context.application.ProfileInput.PreferenceType;
import com.woori.childasset.portfolio.context.application.RecommendationContext.Target;
import com.woori.childasset.portfolio.evaluation.application.PortfolioEvaluationResult.EvaluatedPortfolio;
import com.woori.childasset.portfolio.evaluation.application.PortfolioEvaluationResult.Exclusion;
import com.woori.childasset.portfolio.evaluation.application.PortfolioEvaluationResult.ExclusionReason;
import com.woori.childasset.portfolio.evaluation.application.PortfolioEvaluationResult.RankedPortfolio;
import com.woori.childasset.portfolio.evaluation.application.PortfolioEvaluationResult.ScenarioAmounts;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationResult.BudgetCheck;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationResult.Candidate;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationResult.FutureCashflow;
import com.woori.childasset.portfolio.evaluation.application.ProductEvaluationResult.Scores;
import com.woori.childasset.portfolio.evaluation.application.ProductForecastCalculator.Forecast;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PortfolioEvaluationEngineTest {
    private static final LocalDate TARGET_DATE = LocalDate.of(2036, 12, 2);
    private static final Target TARGET = new Target(UUID.randomUUID(), UUID.randomUUID(), null,
            TARGET_DATE, 120, 1_000L, 500L);
    private final PortfolioEvaluationEngine engine = new PortfolioEvaluationEngine();

    @Test
    void sumsForecastsAndSeparatesCappedScoresFromDisplayedAchievement() {
        var first = item("A", "1", 300, 80, 20, forecast(400, 600, 650, 5L));
        var earlierPayout = new Forecast(100, 400, 600, 650, null, TARGET_DATE.minusYears(9), 7L, "test-f06");
        var second = item("B", "1", 100, null, 100, earlierPayout);
        var portfolio = single(BALANCED, combination("combined", first, second));

        assertThat(portfolio.amounts()).isEqualTo(new ScenarioAmounts(800, 1_200, 1_300));
        assertThat(portfolio.achievementRatePercent()).isEqualByComparingTo("120");
        assertThat(portfolio.shortfallKrw()).isZero();
        assertThat(portfolio.surplusKrw()).isEqualTo(200);
        assertThat(portfolio.scores().goalAchievement()).isEqualByComparingTo("100");
        assertThat(portfolio.scores().stability()).isEqualByComparingTo("80");
        assertThat(portfolio.scores().flexibility()).isEqualByComparingTo("80");
        assertThat(portfolio.scores().liquidity()).isEqualByComparingTo("40");
        assertThat(portfolio.scores().weightedScore()).isEqualByComparingTo("75");
        assertThat(portfolio.comparableCostKrw()).isEqualTo(12);
        assertThat(portfolio.combination().unallocatedKrw()).isEqualTo(100);
    }

    @Test
    void appliesPreferenceWeightsAndRenormalizesOnlyWhenAllFlexibilityIsUnavailable() {
        var candidate = combination("scored", item("A", "1", 100, 40, 20, forecast(600, 800, 900, null)));
        Map.of(PreferenceType.STABILITY_FIRST, "57", PreferenceType.FLEXIBILITY_FIRST, "52",
                PreferenceType.RETURN_FIRST, "62", PreferenceType.LIQUIDITY_FIRST, "47", BALANCED, "50")
                .forEach((preference, expected) -> assertThat(single(preference, candidate).scores().weightedScore())
                        .isEqualByComparingTo(expected));

        var unavailable = combination("no-flexibility", item("A", "1", 100, null, 45, forecast(600, 750, 900, null)));
        var portfolio = single(PreferenceType.RETURN_FIRST, unavailable);
        assertThat(portfolio.scores().flexibility()).isNull();
        assertThat(portfolio.scores().weightedScore()).isEqualByComparingTo("67.058824");
        assertThat(portfolio.shortfallKrw()).isEqualTo(250);
        assertThat(portfolio.comparableCostKrw()).isNull();
    }

    @Test
    void returnsAtMostThreeUsingPessimisticThenBaseThenComparableCost() {
        var cheaper = combination("cheaper", item("Z", "1", 100, 50, 50, forecast(1_050, 1_200, 1_400, 5L)));
        var expensive = combination("expensive", item("A", "1", 100, 50, 50, forecast(1_050, 1_200, 1_400, 10L)));
        var higherPessimistic = combination("higher-pessimistic",
                item("C", "1", 100, 50, 50, forecast(1_100, 1_150, 1_400, null)));
        var lowerBase = combination("lower-base", item("D", "1", 100, 50, 50, forecast(1_050, 1_150, 1_400, 1L)));

        var result = evaluate(BALANCED, expensive, cheaper, lowerBase, higherPessimistic);

        assertThat(result.evaluatedCount()).isEqualTo(4);
        assertThat(result.recommendations()).extracting(RankedPortfolio::rank).containsExactly(1, 2, 3);
        assertThat(result.recommendations()).extracting(ranked -> ranked.portfolio().combination().candidateKey())
                .containsExactly("higher-pessimistic", "cheaper", "expensive");
    }

    @Test
    void comparesProductThenOptionCodesAcrossAFullTieWithAnUnknownCost() {
        var unknown = combination("unknown", item("B", "1", 100, 50, 50, forecast(900, 1_000, 1_100, null)));
        var cheaper = combination("cheaper", item("A", "2", 100, 50, 50, forecast(900, 1_000, 1_100, 1L)));
        var expensive = combination("expensive", item("A", "1", 100, 50, 50, forecast(900, 1_000, 1_100, 100L)));

        var result = evaluate(BALANCED, unknown, cheaper, expensive);

        assertThat(result.recommendations()).extracting(ranked -> ranked.portfolio().combination().candidateKey())
                .containsExactly("expensive", "cheaper", "unknown");
    }

    @Test
    void excludesLateMalformedAndOverflowingForecastsAndKeepsValidCandidates() {
        var good = combination("good", item("A", "1", 100, 50, 50, forecast(0, 700, 900, 0L)));
        var late = combination("late", item("B", "1", 100, 50, 50,
                new Forecast(100, 600, 700, 800, null, TARGET_DATE.plusDays(1), 0L, "test-f06")));
        var malformed = combination("malformed", item("C", "1", 100, 50, 50, forecast(800, 700, 900, 0L)));
        var missingScore = combination("missing-score", item("F", "1", 100, 50, null, forecast(0, 700, 900, null)));
        var huge = forecast(Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE, 0L);
        var overflowing = combination("overflowing", item("D", "1", 100, 50, 50, huge),
                item("E", "1", 100, 50, 50, huge));

        var result = evaluate(BALANCED, good, late, malformed, overflowing, missingScore);

        assertThat(result.evaluatedCount()).isOne();
        assertThat(result.recommendations()).singleElement()
                .satisfies(ranked -> assertThat(ranked.portfolio().combination()).isSameAs(good));
        assertThat(result.exclusions()).containsExactly(
                new Exclusion("late", ExclusionReason.INVALID_FORECAST),
                new Exclusion("malformed", ExclusionReason.INVALID_FORECAST),
                new Exclusion("overflowing", ExclusionReason.AMOUNT_OVERFLOW),
                new Exclusion("missing-score", ExclusionReason.INVALID_PRODUCT_SCORES));
        assertThat(evaluate(BALANCED).recommendations()).isEmpty();
    }

    private EvaluatedPortfolio single(PreferenceType preference, Combination combination) {
        var result = evaluate(preference, combination);
        assertThat(result.exclusions()).isEmpty();
        return result.recommendations().getFirst().portfolio();
    }

    private PortfolioEvaluationResult evaluate(PreferenceType preference, Combination... combinations) {
        return engine.evaluate(new PortfolioCombinationResult(List.of(combinations), combinations.length, Map.of(),
                Set.of()), TARGET, preference);
    }

    private static Combination combination(String key, Candidate... items) {
        var selected = List.of(items);
        long monthly = selected.stream().mapToLong(Candidate::applicableMonthlyKrw).sum();
        return new Combination(key, selected, monthly, TARGET.monthlyBudgetKrw() - monthly, WITHIN_AVAILABLE);
    }

    private static Candidate item(String product, String option, long monthly, Integer flexibility, Integer liquidity,
                                  Forecast forecast) {
        var scores = new Scores(BigDecimal.ZERO, flexibility == null ? null : BigDecimal.valueOf(flexibility),
                BigDecimal.ZERO, liquidity == null ? null : BigDecimal.valueOf(liquidity), BigDecimal.ZERO);
        return new Candidate(UUID.randomUUID(), UUID.randomUUID(), product, option, monthly, monthly, 0,
                null, scores, BudgetCheck.NOT_APPLICABLE, FutureCashflow.NOT_APPLICABLE, null, null, forecast);
    }

    private static Forecast forecast(long pessimistic, long base, long optimistic, Long cost) {
        return new Forecast(100, pessimistic, base, optimistic, null, TARGET_DATE, cost, "test-f06");
    }
}
