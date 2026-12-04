package com.voltcanary.dashboard.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum CapabilityHistoryState {
    UNKNOWN;

    @JsonCreator
    public static CapabilityHistoryState fromWire(String value) {
        return valueOf(value);
    }
}
