package com.voltcanary.alert.notification.domain;

import java.util.Locale;

/** Closed set of events accepted by the notification delivery lifecycle. */
public enum NotificationEventType {
    ALERT_CREATED,
    ALERT_ESCALATED,
    NOTIFICATION_TEST;

    public static NotificationEventType parse(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("deliveryEventType is required");
        }
        return valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
