package com.voltcanary.common.events.identity;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum UserStatus {
    ACTIVE,
    DISABLED,
    LOCKED,
    PENDING_VERIFICATION,
    DELETED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static UserStatus fromWire(String value) {
        return valueOf(value);
    }
}
