package com.woori.childasset.planreview.notification;

import java.time.YearMonth;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static com.woori.childasset.planreview.notification.MonthlyCapacityDetector.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class MonthlyCapacityDetectorTest {
    private static final YearMonth MARCH = YearMonth.of(2026, 3);
    private static final Baseline BASELINE = new Baseline(MARCH.minusMonths(3), 600_000);
    private final MonthlyCapacityDetector detector = new MonthlyCapacityDetector();

    private Map<YearMonth, MonthlyValue> values(long january, long february, long march) {
        return new HashMap<>(Map.of(
                MARCH.minusMonths(2), new MonthlyValue(january, true),
                MARCH.minusMonths(1), new MonthlyValue(february, true),
                MARCH, new MonthlyValue(march, true)));
    }

    @ParameterizedTest
    @CsvSource({
            "550000, 540000, 530000, DECREASE",
            "550000, 550000, 550000, DECREASE",
            "650000, 660000, 650000, INCREASE",
            "650000, 650000, 650000, INCREASE",
            "550000, 550001, 530000, NO_CHANGE_SIGNAL",
            "650000, 649999, 660000, NO_CHANGE_SIGNAL",
            "550000, 650000, 550000, NO_CHANGE_SIGNAL"
    })
    void comparesEachMonthAgainstOriginalBaseline(long january, long february,
                                                  long march, Result expected) {
        assertEquals(expected, detector.detect(BASELINE, MARCH, true, values(january, february, march)));
    }

    @Test
    void defersWhenMonthMissingEvenWithThreeOtherValues() {
        var months = values(550_000, 540_000, 530_000);
        months.remove(MARCH.minusMonths(1));
        months.put(MARCH.minusMonths(3), new MonthlyValue(520_000, true));
        assertEquals(Result.DEFERRED, detector.detect(BASELINE, MARCH, true, months));
    }

    @Test
    void defersWhenLatestMonthIsUnconfirmedEvenIfEarlierValuesMissThreshold() {
        var months = values(600_000, 600_000, 530_000);
        months.put(MARCH, new MonthlyValue(530_000, false));
        assertEquals(Result.DEFERRED, detector.detect(BASELINE, MARCH, true, months));
    }

    @Test
    void defersWhenBaselineMissing() {
        assertEquals(Result.DEFERRED, detector.detect(null, MARCH, true, values(0, 0, 0)));
    }

    @Test
    void defersWhenAnalysisScopeChanged() {
        assertEquals(Result.DEFERRED, detector.detect(BASELINE, MARCH, false, values(0, 0, 0)));
    }

    @Test
    void baselineMonthCannotCountAsOneOfTheThreeMonths() {
        var januaryBaseline = new Baseline(MARCH.minusMonths(2), 600_000);
        assertEquals(Result.DEFERRED, detector.detect(januaryBaseline, MARCH, true, values(0, 0, 0)));
    }

    @Test
    void laterWindowUsesOriginalBaselineAndOnlyTheLatestThreeMonths() {
        var months = values(600_000, 550_000, 550_000);
        YearMonth april = MARCH.plusMonths(1);
        months.put(april, new MonthlyValue(550_000, true));
        assertEquals(Result.DECREASE, detector.detect(BASELINE, april, true, months));
    }
}
