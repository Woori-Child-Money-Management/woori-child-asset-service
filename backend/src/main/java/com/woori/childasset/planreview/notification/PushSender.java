package com.woori.childasset.planreview.notification;

import java.util.UUID;

public interface PushSender {
    enum Outcome {
        ACCEPTED,
        TEMPORARILY_REJECTED,
        REJECTED,
        UNKNOWN
    }

    Outcome send(UUID eventId, MonthlyCapacityDetector.Result direction);
}
