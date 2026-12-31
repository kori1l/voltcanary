package com.voltcanary.alert.notification.domain;

import java.util.Locale;
import java.util.Optional;

/** A type without a delivery adapter can be stored, but its deliveries fail permanently. */
public enum NotificationChannelType {
    EMAIL,
    WEBHOOK,
    TELEGRAM,
    SLACK,
    SMS,
    PUSH;

    public static Optional<NotificationChannelType> parse(String value) {
        String name = value.trim().toUpperCase(Locale.ROOT);
        for (NotificationChannelType type : values()) {
            if (type.name().equals(name)) {
                return Optional.of(type);
            }
        }
        return Optional.empty();
    }
}
