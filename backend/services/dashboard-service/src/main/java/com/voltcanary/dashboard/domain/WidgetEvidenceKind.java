package com.voltcanary.dashboard.domain;

import java.util.List;

/** Evidence ownership is attached to manifest result kinds, independent of editor widget names. */
public enum WidgetEvidenceKind {
    POSITIONS("positions"),
    COUNT("telemetry"),
    VALUE("telemetry"),
    SERIES("telemetry"),
    SUMMARY("telemetry"),
    ENERGY("energy"),
    ENERGY_RANKING("energy"),
    COST("cost"),
    OPERATIONS("operations"),
    QUALITY("telemetry", "analytics"),
    RISK("analytics"),
    PREDICTION("analytics"),
    INCIDENTS("incidents"),
    MAINTENANCE("maintenance"),
    MATRIX("telemetry", "analytics", "incidents"),
    NOTE,
    CONFIGURED_RECORDS,
    RULE_WINDOW_RESULT;

    private final List<String> owners;

    WidgetEvidenceKind(String... owners) {
        this.owners = List.of(owners);
    }

    public List<String> owners() {
        return owners;
    }

    public boolean registeredMetric() {
        return this == VALUE || this == SERIES || this == SUMMARY;
    }
}
