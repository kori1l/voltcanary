package com.voltcanary.alert.configurable.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum GrantReviewStatus {
    RESERVED,
    PREPARED,
    APPLYING,
    UNKNOWN,
    SUCCEEDED,
    FAILED,
    EXPIRED,
    CANCELLED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static GrantReviewStatus fromWire(String value) {
        return valueOf(value);
    }
}
