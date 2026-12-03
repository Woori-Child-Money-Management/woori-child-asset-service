package com.woori.childasset.planreview.notification;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.YearMonth;
import java.util.List;

@Component
public class MonthlySignalBatch {
    public record Signal(String deliveryId, ChangeNotificationService.ConfirmedMonth month) {}

    /** BE2가 커밋한 변경분을 보정·재시작 시에도 다시 읽을 수 있는 순서로 제공한다. */
    public interface Source {
        List<Signal> pending(int limit);

        MonthlyCapacityDetector.MonthlyValue read(Signal signal, YearMonth month);

        void acknowledge(String deliveryId);
    }

    private final ObjectProvider<Source> sources;
    private final ChangeNotificationService changes;

    public MonthlySignalBatch(ObjectProvider<Source> sources, ChangeNotificationService changes) {
        this.sources = sources;
        this.changes = changes;
    }

    @Scheduled(fixedDelayString = "${be4.month.poll-ms:30000}")
    public void catchUp() {
        Source source = sources.getIfAvailable();
        if (source == null) return;
        for (Signal signal : source.pending(100)) {
            changes.onMonthlyCapacityConfirmed(signal.month(), month -> source.read(signal, month));
            source.acknowledge(signal.deliveryId());
        }
    }
}
