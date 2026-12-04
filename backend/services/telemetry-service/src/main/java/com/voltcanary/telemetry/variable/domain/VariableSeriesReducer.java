package com.voltcanary.telemetry.variable.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum VariableSeriesReducer {
    AVG,
    MIN,
    MAX;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static VariableSeriesReducer fromWire(String value) {
        return valueOf(value);
    }

    public VariableAggregationMode aggregationMode() {
        return switch (this) {
            case AVG -> VariableAggregationMode.AVG_BY_REVISION_UNFILLED;
            case MIN -> VariableAggregationMode.MIN_BY_REVISION_UNFILLED;
            case MAX -> VariableAggregationMode.MAX_BY_REVISION_UNFILLED;
        };
    }
}
