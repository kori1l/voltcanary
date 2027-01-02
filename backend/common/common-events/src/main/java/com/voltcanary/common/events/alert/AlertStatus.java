package com.voltcanary.common.events.alert;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum AlertStatus {
    OPEN,
    ACKNOWLEDGED,
    RESOLVED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static AlertStatus fromWire(String value) {
        return valueOf(value);
    }
}
