package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Confirmation state admitted by the assistant fact contract. */
public enum FactConfirmation {
    PROPOSED,
    CONFIRMED,
    NOT_REQUIRED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static FactConfirmation fromWire(String value) {
        return valueOf(value);
    }
}
