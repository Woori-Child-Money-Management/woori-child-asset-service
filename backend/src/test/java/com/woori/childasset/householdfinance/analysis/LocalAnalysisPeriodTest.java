package com.woori.childasset.householdfinance.analysis;
import com.woori.childasset.householdfinance.collection.FinanceCollectionService;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.*;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
class LocalAnalysisPeriodTest {
    @Test
    void baselineUsesEachRequestTimeAndFollowUpKeepsItsConfiguredDate() {
        var periods = new LocalAnalysisPeriod();
        var requestClock = mock(Clock.class);
        when(requestClock.instant()).thenReturn(
                Instant.parse("2026-12-31T14:59:59Z"), Instant.parse("2026-12-31T15:00:00Z"));
        var fallback = Clock.fixed(Instant.EPOCH, ZoneId.of("Asia/Seoul"));
        var collection = new FinanceCollectionService((actor, family, from, to) -> List.of(), null,
                periods.clock(fallback));
        var delegate = mock(FinanceAnalysisController.class);
        var actor = UUID.randomUUID();
        var family = UUID.randomUUID();
        when(delegate.start(any(), eq(family.toString()), anyString(), anyMap())).thenAnswer(call -> {
            var result = collection.collect(actor, family);
            return ResponseEntity.ok(List.of(result.from(), result.to()));
        });
        var controller = new LocalAnalysisPeriodController(delegate, periods, requestClock,
                Instant.parse("2027-03-04T01:00:00Z"));

        var first = controller.start(actor::toString, family.toString(), UUID.randomUUID().toString(),
                new LocalAnalysisPeriodController.Period("BASELINE"));
        var followUp = controller.start(actor::toString, family.toString(), UUID.randomUUID().toString(),
                new LocalAnalysisPeriodController.Period("FOLLOW_UP"));
        var second = controller.start(actor::toString, family.toString(), UUID.randomUUID().toString(),
                new LocalAnalysisPeriodController.Period("BASELINE"));

        assertThat(first.getBody()).isEqualTo(List.of(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 11, 30)));
        assertThat(followUp.getBody()).isEqualTo(List.of(LocalDate.of(2026, 12, 1), LocalDate.of(2027, 2, 28)));
        assertThat(second.getBody()).isEqualTo(List.of(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 12, 31)));
    }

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
