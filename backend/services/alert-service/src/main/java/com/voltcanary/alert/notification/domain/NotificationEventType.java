package com.voltcanary.alert.notification.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import java.util.Locale;

/** Closed set of events accepted by the notification delivery lifecycle. */
public enum NotificationEventType {
    ALERT_CREATED,
    ALERT_RECOVERED,
    ALERT_ESCALATED,
    NOTIFICATION_TEST,
    CONFIGURABLE_RULE_MATCHED,
    MANUAL;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static NotificationEventType parse(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("deliveryEventType is required");
        }
        return valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
