package com.voltcanary.alert.notification.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum NotificationAttemptStatus {
    PENDING,
    PROCESSING,
    SENT,
    FAILED,
    RETRYING,
    DISABLED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static NotificationAttemptStatus fromWire(String value) {
        return valueOf(value);
    }
}
