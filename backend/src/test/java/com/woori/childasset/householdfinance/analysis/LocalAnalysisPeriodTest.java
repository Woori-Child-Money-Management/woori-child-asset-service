package com.woori.childasset.householdfinance.analysis;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import java.time.*;
import java.util.concurrent.*;
class LocalAnalysisPeriodTest {
    @Test void historicalPeriodIsRequestScopedAndClearedAfterFailure() throws Exception {
        var periods=new LocalAnalysisPeriod();
        var fallback=Instant.parse("2026-12-04T00:00:00Z");
        var historical=Instant.parse("2026-01-01T01:00:00Z");
        var clock=periods.clock(Clock.fixed(fallback,ZoneOffset.UTC));
        try(var executor=Executors.newSingleThreadExecutor()) {
            assertThatThrownBy(()->periods.at(historical,()->{
                assertThat(clock.instant()).isEqualTo(historical);
                assertThat(clock.withZone(ZoneId.of("Asia/Seoul")).instant()).isEqualTo(historical);
                try { assertThat(executor.submit(clock::instant).get()).isEqualTo(fallback); }
                catch(Exception e){throw new RuntimeException(e);}
                throw new IllegalStateException("failed request");
            })).isInstanceOf(IllegalStateException.class);
        }
        assertThat(clock.instant()).isEqualTo(fallback);
    }
}
