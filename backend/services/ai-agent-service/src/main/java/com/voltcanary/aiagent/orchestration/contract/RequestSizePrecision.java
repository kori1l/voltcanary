package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Precision of a request/context size declaration. */
public enum RequestSizePrecision {
    EXACT,
    ESTIMATED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static RequestSizePrecision fromWire(String value) {
        return valueOf(value);
    }
}
