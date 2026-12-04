package com.voltcanary.alert.configurable.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum AutomationGrantStatus {
    ACTIVE,
    REVOKED,
    EXPIRED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static AutomationGrantStatus fromWire(String value) {
        return valueOf(value);
    }
}
