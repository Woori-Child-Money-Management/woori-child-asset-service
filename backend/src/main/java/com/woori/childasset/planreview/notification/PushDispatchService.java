package com.woori.childasset.planreview.notification;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import com.woori.childasset.planreview.notification.ChangeNotificationService.PushQueued;
import com.woori.childasset.planreview.notification.PushSender.Outcome;
import com.woori.childasset.planreview.notification.MonthlyCapacityDetector.Result;

@Service
@EnableScheduling
public class PushDispatchService {
    private final JdbcTemplate db;
    private final PushSender sender;
    private final TransactionTemplate transaction;

    public PushDispatchService(JdbcTemplate db, PushSender sender, PlatformTransactionManager manager) {
        this.db = db;
        this.sender = sender;
        transaction = new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @TransactionalEventListener
    public void dispatch(PushQueued push) {
        String id = push.eventId().toString();
        // 발송 전 UNKNOWN을 커밋한다. 호출 도중 중단되면 수락 여부가 불명이라 재전송하지 않는다.
        int claimed = transaction.execute(status -> db.update("""
                UPDATE push_deliveries SET status = 'UNKNOWN', attempt_count = attempt_count + 1,
                    last_attempted_at = CURRENT_TIMESTAMP(6)
                WHERE event_id = ? AND status = 'PENDING' AND attempt_count < 2
                """, id));
        if (claimed == 0) {
            return;
        }
        Outcome outcome = sender.send(push.eventId(), push.direction());
        transaction.executeWithoutResult(status -> db.update("""
                UPDATE push_deliveries SET status =
                    CASE WHEN ? = 'TEMPORARILY_REJECTED' AND attempt_count = 1 THEN 'PENDING' ELSE ? END
                WHERE event_id = ?
                """, outcome.name(), outcome.name(), id));
    }

    // 커밋 직후 재시작했거나 제공자가 명시적으로 일시 거절한 요청을 다시 가져온다.
    @Scheduled(fixedDelayString = "${be4.push.poll-delay-ms:30000}",
               initialDelayString = "${be4.push.poll-delay-ms:30000}")
    public void dispatchPending() {
        var pending = db.query("""
                SELECT e.id, e.direction FROM push_deliveries p JOIN review_events e ON e.id = p.event_id
                WHERE p.status = 'PENDING' ORDER BY p.updated_at, p.event_id LIMIT 100
                """, (row, index) -> new PushQueued(UUID.fromString(row.getString("id")),
                        Result.valueOf(row.getString("direction"))));
        pending.forEach(this::dispatch);
    }
}
