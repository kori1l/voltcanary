package com.voltcanary.common.events.identity;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum AccountStatus {
    ACTIVE,
    DISABLED,
    DELETED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static AccountStatus fromWire(String value) {
        return valueOf(value);
    }
}
