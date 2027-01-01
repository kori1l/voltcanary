package com.voltcanary.dashboard.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import java.util.List;

/** Evidence ownership is attached to manifest result kinds, independent of editor widget names. */
public enum WidgetEvidenceKind {
    POSITIONS(EvidenceOwner.POSITIONS),
    COUNT(EvidenceOwner.TELEMETRY),
    VALUE(EvidenceOwner.TELEMETRY),
    SERIES(EvidenceOwner.TELEMETRY),
    SUMMARY(EvidenceOwner.TELEMETRY),
    ENERGY(EvidenceOwner.ENERGY),
    ENERGY_RANKING(EvidenceOwner.ENERGY),
    COST(EvidenceOwner.COST),
    OPERATIONS(EvidenceOwner.OPERATIONS),
    QUALITY(EvidenceOwner.TELEMETRY, EvidenceOwner.ANALYTICS),
    RISK(EvidenceOwner.ANALYTICS),
    PREDICTION(EvidenceOwner.ANALYTICS),
    INCIDENTS(EvidenceOwner.INCIDENTS),
    MAINTENANCE(EvidenceOwner.MAINTENANCE),
    MATRIX(EvidenceOwner.TELEMETRY, EvidenceOwner.ANALYTICS, EvidenceOwner.INCIDENTS),
    NOTE,
    CONFIGURED_RECORDS,
    RULE_WINDOW_RESULT;

    private final List<EvidenceOwner> owners;

    WidgetEvidenceKind(EvidenceOwner... owners) {
        this.owners = List.of(owners);
    }

    @JsonCreator
    public static WidgetEvidenceKind fromWire(String value) {
        return valueOf(value);
    }

    public List<EvidenceOwner> owners() {
        return owners;
    }

    public boolean registeredMetric() {
        return this == VALUE || this == SERIES || this == SUMMARY;
    }
}
