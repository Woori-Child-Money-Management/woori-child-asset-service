package com.woori.childasset.planreview.notification;

import java.time.YearMonth;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.woori.childasset.planreview.notification.MonthlyCapacityDetector.Baseline;
import com.woori.childasset.planreview.notification.MonthlyCapacityDetector.MonthlyValue;
import com.woori.childasset.planreview.notification.MonthlyCapacityDetector.Result;

@Service
public class ChangeNotificationService {
    public record ConfirmedMonth(UUID familyId, String scopeKey, UUID baselineAnalysisId,
                                 Baseline baseline, YearMonth month, boolean sameAnalysisScope) {}

    record PushQueued(UUID eventId, Result direction) {}

    private final MonthlyCapacityDetector detector = new MonthlyCapacityDetector();
    private final JdbcTemplate db;
    private final ApplicationEventPublisher events;
    private final org.springframework.beans.factory.ObjectProvider<FcmPushSender.Devices> devices;

    public ChangeNotificationService(JdbcTemplate db, ApplicationEventPublisher events,
                                     org.springframework.beans.factory.ObjectProvider<FcmPushSender.Devices> devices) {
        this.devices=devices;
        this.db = db;
        this.events = events;
    }

    /**
     * 월 확정 커밋 후 호출한다. lookup은 같은 분석 범위의 과거 월도 조회할 수 있어야 한다.
     * 해당 월 데이터가 실제로 없으면 null을 반환한다. 조회 장애는 예외로 전달한다.
     */
    @Transactional
    public Optional<UUID> onMonthlyCapacityConfirmed(ConfirmedMonth signal,
                                                     Function<YearMonth, MonthlyValue> lookup) {
        if (signal.baseline() == null || signal.baseline().month() == null
                || !signal.sameAnalysisScope() || signal.month() == null) {
            return Optional.empty();
        }
        YearMonth end = signal.month();
        YearMonth start = end.minusMonths(2);
        Map<YearMonth, MonthlyValue> window = new HashMap<>();
        for (int offset = 0; offset < 3; offset++) {
            YearMonth month = start.plusMonths(offset);
            window.put(month, lookup.apply(month));
        }
        Result direction = detector.detect(signal.baseline(), end, true, window);
        if (direction != Result.INCREASE && direction != Result.DECREASE) {
            return Optional.empty();
        }

        // 네 번째 달 이후에도 같은 시작월을 얻도록 직전 세 달 창을 역순으로 확인한다.
        while (start.minusMonths(1).isAfter(signal.baseline().month())) {
            YearMonth previous = start.minusMonths(1);
            window.put(previous, lookup.apply(previous));
            if (detector.detect(signal.baseline(), previous.plusMonths(2), true, window) != direction) {
                break;
            }
            start = previous;
        }

        String candidate = UUID.randomUUID().toString();
        db.update("""
                INSERT INTO review_events
                    (id, family_id, scope_key, baseline_analysis_id, direction, streak_start_month, detected_month, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'OPEN')
                ON DUPLICATE KEY UPDATE id = review_events.id
                """, candidate, signal.familyId().toString(), signal.scopeKey(), signal.baselineAnalysisId().toString(),
                direction.name(), start.atDay(1), end.atDay(1));
        String stored = db.queryForObject("""
                SELECT id FROM review_events
                WHERE family_id = ? AND scope_key = ? AND direction = ? AND streak_start_month = ?
                FOR UPDATE
                """, String.class, signal.familyId().toString(), signal.scopeKey(), direction.name(), start.atDay(1));
        UUID eventId = UUID.fromString(stored);
        if (candidate.equals(stored)) {
            var registry=devices.getIfAvailable();
            String device=registry==null ? null : registry.recipient(signal.familyId(),signal.scopeKey()).map(UUID::toString).orElse(null);
            db.update("INSERT INTO push_deliveries (event_id, device_id,status) VALUES (?, ?, 'PENDING')", stored,device);
            events.publishEvent(new PushQueued(eventId, direction));
        }
        return Optional.of(eventId);
    }
}
