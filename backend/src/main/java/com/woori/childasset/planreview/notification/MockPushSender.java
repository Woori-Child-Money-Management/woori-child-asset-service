package com.woori.childasset.planreview.notification;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="be4.push.mode",havingValue="mock",matchIfMissing=true)
public class MockPushSender implements PushSender {

    private static final Logger log = LoggerFactory.getLogger(MockPushSender.class);

    public Outcome send(UUID eventId, MonthlyCapacityDetector.Result direction) {
        log.info("Mock family push: eventId={}, direction={}", eventId, direction);
        return Outcome.ACCEPTED;
    }
}
