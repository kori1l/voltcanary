package com.voltcanary.device.variable.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum VariableRevisionState {
    DRAFT,
    PUBLISHED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static VariableRevisionState fromWire(String value) {
        return valueOf(value);
    }
}
