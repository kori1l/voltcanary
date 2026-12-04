package com.voltcanary.alert.configurable.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum GrantRevocationStatus {
    PENDING,
    UNKNOWN,
    SUCCEEDED,
    FAILED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static GrantRevocationStatus fromWire(String value) {
        return valueOf(value);
    }
}
