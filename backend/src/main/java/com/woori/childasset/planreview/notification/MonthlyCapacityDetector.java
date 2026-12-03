package com.woori.childasset.planreview.notification;

import java.time.YearMonth;
import java.util.Map;

public final class MonthlyCapacityDetector {
    private static final long THRESHOLD_KRW = 50_000L;

    public enum Result { INCREASE, DECREASE, NO_CHANGE_SIGNAL, DEFERRED }

    public record Baseline(YearMonth month, long availableKrw) {}

    public record MonthlyValue(long availableKrw, boolean confirmed) {}

    /**
     * baseline은 최초 확정 분석값, throughMonth는 완료월 확정 신호의 대상 월이다.
     * sameAnalysisScope는 조회 측이 가족·보호자·수집 범위·산식 일치를 검증한 결과다.
     */
    public Result detect(Baseline baseline, YearMonth throughMonth, boolean sameAnalysisScope,
                         Map<YearMonth, MonthlyValue> monthlyValues) {
        if (baseline == null || baseline.month() == null || throughMonth == null
                || monthlyValues == null || !sameAnalysisScope) {
            return Result.DEFERRED;
        }

        YearMonth firstMonth = throughMonth.minusMonths(2);
        if (!firstMonth.isAfter(baseline.month())) {
            return Result.DEFERRED;
        }

        long reference = baseline.availableKrw();
        boolean allIncreased = reference <= Long.MAX_VALUE - THRESHOLD_KRW;
        boolean allDecreased = reference >= Long.MIN_VALUE + THRESHOLD_KRW;
        for (int offset = 0; offset < 3; offset++) {
            MonthlyValue value = monthlyValues.get(firstMonth.plusMonths(offset));
            if (value == null || !value.confirmed()) {
                return Result.DEFERRED;
            }
            allIncreased = allIncreased && value.availableKrw() >= reference + THRESHOLD_KRW;
            allDecreased = allDecreased && value.availableKrw() <= reference - THRESHOLD_KRW;
        }
        if (allIncreased) {
            return Result.INCREASE;
        }
        if (allDecreased) {
            return Result.DECREASE;
        }
        return Result.NO_CHANGE_SIGNAL;
    }
}
