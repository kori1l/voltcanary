package com.voltcanary.dashboard.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum CapabilityObservationState {
    UNKNOWN,
    EMPTY,
    OBSERVED,
    MISSING;

    @JsonCreator
    public static CapabilityObservationState fromWire(String value) {
        return valueOf(value);
    }
}
