package com.voltcanary.alert.domain;

/** What happened to an alert. The names are stored in {@code alert_events.event_type}. */
public enum AlertEventType {
    ANOMALY_DETECTED,
    RISK_SCORE_CHANGED,
    /** A recovering threshold rule opened the alert. */
    OPEN,
    ACKNOWLEDGED,
    RESOLVED,
    ESCALATED,
    ALERT_RECOVERED,
    AUTO_RESOLVED_BY_MAINTENANCE,
    CONFIGURABLE_RULE_MATCHED,
    CONFIGURABLE_RULE_RETRACTED,
    CONFIGURABLE_RULE_REOPENED,
}
