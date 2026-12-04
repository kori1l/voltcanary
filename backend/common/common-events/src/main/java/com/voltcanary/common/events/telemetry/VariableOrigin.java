package com.voltcanary.common.events.telemetry;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum VariableOrigin {
    OBSERVED,
    DERIVED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static VariableOrigin fromWire(String value) {
        return valueOf(value);
    }
}
