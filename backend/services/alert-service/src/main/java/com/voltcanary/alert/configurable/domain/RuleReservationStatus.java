package com.voltcanary.alert.configurable.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum RuleReservationStatus {
    RESERVED,
    EXPIRED,
    CANCELLED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static RuleReservationStatus fromWire(String value) {
        return valueOf(value);
    }
}
