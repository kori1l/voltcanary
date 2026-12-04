package com.voltcanary.dashboard.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum CapabilityReadiness {
    COMPATIBLE,
    REQUIRES_CONFIGURATION;

    @JsonCreator
    public static CapabilityReadiness fromWire(String value) {
        return valueOf(value);
    }
}
