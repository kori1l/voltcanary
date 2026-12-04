package com.voltcanary.dashboard.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum CapabilityPurpose {
    CURRENT,
    HISTORY,
    MAP,
    DOMAIN;

    @JsonCreator
    public static CapabilityPurpose fromWire(String value) {
        return valueOf(value);
    }
}
