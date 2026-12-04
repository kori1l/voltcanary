package com.voltcanary.alert.notification.application;

/** Delivery observations retain metric labels independently of persisted attempt state. */
enum NotificationDeliveryMetricOutcome {
    SENT("sent"),
    DISABLED("disabled"),
    SUPPRESSED("suppressed"),
    FAILED("failed"),
    RETRYING("retrying");

    private final String tag;

    NotificationDeliveryMetricOutcome(String tag) {
        this.tag = tag;
    }

    String tag() {
        return tag;
    }
}
