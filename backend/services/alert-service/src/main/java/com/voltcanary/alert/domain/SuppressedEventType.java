package com.voltcanary.alert.domain;

/** What a maintenance window kept from opening an alert, or closed when it was already open. */
public enum SuppressedEventType {
    ANOMALY_DETECTED,
    RISK_SCORE_CHANGED,
    THRESHOLD,
    CONFIGURABLE_RULE_MATCHED,
    EXISTING_ALERT,
}
