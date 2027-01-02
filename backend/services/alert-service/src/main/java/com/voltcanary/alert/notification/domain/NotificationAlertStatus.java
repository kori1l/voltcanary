package com.voltcanary.alert.notification.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.voltcanary.common.events.alert.AlertStatus;

/** Notification projection of alert state, including a synthetic delivery test. */
public enum NotificationAlertStatus {
    OPEN,
    ACKNOWLEDGED,
    RESOLVED,
    TEST;

    public static NotificationAlertStatus from(AlertStatus status) {
        return switch (status) {
            case OPEN -> OPEN;
            case ACKNOWLEDGED -> ACKNOWLEDGED;
            case RESOLVED -> RESOLVED;
        };
    }

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static NotificationAlertStatus fromWire(String value) {
        return valueOf(value);
    }
}
