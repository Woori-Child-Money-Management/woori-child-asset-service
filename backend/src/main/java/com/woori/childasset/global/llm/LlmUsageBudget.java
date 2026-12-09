package com.woori.childasset.global.llm;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;

/** 프로세스별 UTC 일일 토큰 사용량. 응답을 받은 뒤 집계하므로 마지막 호출만큼은 상한을 넘을 수 있다. */
public final class LlmUsageBudget {
    private final long dailyLimit;
    private final Clock clock;
    private LocalDate day;
    private long used;

    public LlmUsageBudget(long dailyLimit, Clock clock) {
        this.dailyLimit = dailyLimit;
        this.clock = clock;
    }

    public synchronized void ensureAvailable() {
        roll();
        if (used >= dailyLimit)
            throw new LlmUnavailableException(LlmUnavailableException.Code.AI_BUDGET_EXCEEDED, null);
    }

    public synchronized long record(long tokens) {
        roll();
        used += Math.max(0, tokens);
        return used;
    }

    public synchronized long used() {
        roll();
        return used;
    }

    private void roll() {
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        if (!today.equals(day)) {
            day = today;
            used = 0;
        }
    }
}
