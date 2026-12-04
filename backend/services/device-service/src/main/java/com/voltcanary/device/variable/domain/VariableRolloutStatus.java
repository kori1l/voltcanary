package com.voltcanary.device.variable.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum VariableRolloutStatus {
    PENDING,
    APPLIED,
    FAILED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static VariableRolloutStatus fromWire(String value) {
        return valueOf(value);
    }
}
