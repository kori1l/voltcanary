package com.voltcanary.alert.domain;

import com.voltcanary.common.events.alert.AlertSeverity;
import java.util.Locale;

/** Level that analytics sends as text with an anomaly or a risk score. */
public enum AnalyticsLevel {
    LOW(AlertSeverity.INFO),
    MEDIUM(AlertSeverity.WARNING),
    HIGH(AlertSeverity.HIGH),
    CRITICAL(AlertSeverity.CRITICAL);

    private final AlertSeverity alertSeverity;

    AnalyticsLevel(AlertSeverity alertSeverity) {
        this.alertSeverity = alertSeverity;
    }

    public AlertSeverity alertSeverity() {
        return alertSeverity;
    }

    /** A missing or unknown level must not lose the event, so the caller names the fallback. */
    public static AnalyticsLevel parse(String wireValue, AnalyticsLevel fallback) {
        if (wireValue == null) {
            return fallback;
        }
        String name = wireValue.toUpperCase(Locale.ROOT);
        for (AnalyticsLevel level : values()) {
            if (level.name().equals(name)) {
                return level;
            }
        }
        return fallback;
    }
}
