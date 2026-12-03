package com.woori.childasset;

import java.time.YearMonth;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;

import com.woori.childasset.planreview.notification.*;
import com.woori.childasset.planreview.notification.ChangeNotificationService.ConfirmedMonth;
import com.woori.childasset.planreview.notification.MonthlyCapacityDetector.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

import static com.woori.childasset.planreview.notification.PushSender.Outcome.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = "be4.push.poll-delay-ms=3600000")
@Import(TestcontainersConfiguration.class)
@Tag("integration")
class ChangeNotificationIntegrationTest {
    private static final YearMonth BASE_MONTH = YearMonth.of(2025, 12);
    private final UUID familyId = UUID.randomUUID();
    private final UUID analysisId = UUID.randomUUID();
    private final Map<YearMonth, MonthlyValue> history = new HashMap<>();

    @Autowired ChangeNotificationService service;
    @Autowired PushDispatchService dispatcher;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate transaction;
    @MockitoSpyBean MockPushSender sender;

    @BeforeEach
    void clearTestTables() {
        db.update("DELETE FROM push_deliveries");
        db.update("DELETE FROM review_events");
        new PlanReviewTestData(db).baseline(familyId, analysisId, 600000, UUID.randomUUID());
    }

    private ConfirmedMonth signal(int offset) {
        return new ConfirmedMonth(familyId, "scope", analysisId, new Baseline(BASE_MONTH, 600_000),
                BASE_MONTH.plusMonths(offset), true);
    }

    private void setValues(long... amounts) {
        for (int i = 0; i < amounts.length; i++) {
            history.put(BASE_MONTH.plusMonths(i + 1), new MonthlyValue(amounts[i], true));
        }
    }

    private UUID detect(int offset) {
        return service.onMonthlyCapacityConfirmed(signal(offset), history::get).orElseThrow();
    }

    @ParameterizedTest
    @EnumSource(value = Result.class, names = {"INCREASE", "DECREASE"})
    void duplicateSignalAndFourthMonthReuseOneEventAndOnePush(Result direction) {
        long amount = direction == Result.INCREASE ? 650_000 : 550_000;
        setValues(amount, amount, amount, amount);
        UUID id = detect(3);
        assertThat(detect(3)).isEqualTo(id);
        assertThat(detect(4)).isEqualTo(id);
        dispatcher.dispatchPending();
        assertThat(db.queryForList("SELECT id FROM review_events", String.class)).containsExactly(id.toString());
        assertThat(db.queryForList("SELECT event_id FROM push_deliveries", String.class)).containsExactly(id.toString());
        assertThat(db.queryForObject("SELECT attempt_count FROM push_deliveries", Integer.class)).isOne();
        assertThat(db.queryForObject("SELECT status FROM push_deliveries", String.class)).isEqualTo("ACCEPTED");
        verify(sender, times(1)).send(id, direction);
    }

    @Test
    void concurrentSignalsSendOnce() throws Exception {
        setValues(550_000, 540_000, 530_000);
        var start = new CyclicBarrier(2);
        Callable<UUID> worker = () -> {
            start.await();
            return detect(3);
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(worker);
            var second = pool.submit(worker);
            UUID id = first.get();
            assertThat(second.get()).isEqualTo(id);
            verify(sender).send(id, Result.DECREASE);
        }
    }

    @Test
    void newStreakAfterBreakGetsNewEvent() {
        setValues(550_000, 550_000, 550_000, 600_000, 550_000, 550_000, 550_000);
        UUID first = detect(3);
        assertThat(service.onMonthlyCapacityConfirmed(signal(4), history::get)).isEmpty();
        UUID second = detect(7);
        assertThat(second).isNotEqualTo(first);
        verify(sender).send(first, Result.DECREASE);
        verify(sender).send(second, Result.DECREASE);
    }

    @Test
    void missingOrMixedValuesDoNotQueuePush() {
        setValues(550_000, 650_000);
        assertThat(service.onMonthlyCapacityConfirmed(signal(3), history::get)).isEmpty();
        history.put(BASE_MONTH.plusMonths(3), new MonthlyValue(550_000, true));
        assertThat(service.onMonthlyCapacityConfirmed(signal(3), history::get)).isEmpty();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM review_events", Integer.class)).isZero();
        verifyNoInteractions(sender);
    }

    @Test
    void rollbackDoesNotSend() {
        setValues(650_000, 650_000, 650_000);
        transaction.executeWithoutResult(status -> {
            detect(3);
            verifyNoInteractions(sender);
            status.setRollbackOnly();
        });
        assertThat(db.queryForObject("SELECT COUNT(*) FROM push_deliveries", Integer.class)).isZero();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM review_events", Integer.class)).isZero();
        verifyNoInteractions(sender);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void retriesOnlyExplicitTemporaryRejection(boolean rejected) {
        doReturn(rejected ? TEMPORARILY_REJECTED : UNKNOWN, TEMPORARILY_REJECTED)
                .when(sender).send(any(), any());
        setValues(650_000, 650_000, 650_000);
        UUID id = detect(3);
        dispatcher.dispatchPending();
        dispatcher.dispatchPending();
        verify(sender, times(rejected ? 2 : 1)).send(id, Result.INCREASE);
    }
}
