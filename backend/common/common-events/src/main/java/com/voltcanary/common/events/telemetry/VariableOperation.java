package com.voltcanary.common.events.telemetry;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum VariableOperation {
    INPUT,
    CONSTANT,
    CONVERT,
    ADD,
    SUBTRACT,
    MULTIPLY,
    DIVIDE;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static VariableOperation fromWire(String value) {
        return valueOf(value);
    }
}
