package com.voltcanary.telemetry.variable.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum VariableAggregationMode {
    RAW,
    LATEST,
    AVG_BY_REVISION_UNFILLED,
    MIN_BY_REVISION_UNFILLED,
    MAX_BY_REVISION_UNFILLED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static VariableAggregationMode fromWire(String value) {
        return valueOf(value);
    }
}
