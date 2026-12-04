package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Admission behavior when no usable price snapshot is available. */
public enum UnknownPriceBehavior {
    STOP,
    RESERVED_UPPER_BOUND;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static UnknownPriceBehavior fromWire(String value) {
        return valueOf(value);
    }
}
