package com.voltcanary.device.variable.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum VariableDefaultStatus {
    UNBOUND,
    PROPAGATING;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static VariableDefaultStatus fromWire(String value) {
        return valueOf(value);
    }
}
