package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Durable state of a budgeted model call; an uncertain call must not be repeated. */
public enum ModelAttemptStatus {
    RESERVED,
    STARTED,
    SUCCEEDED,
    FAILED,
    UNCERTAIN;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static ModelAttemptStatus fromWire(String value) {
        return valueOf(value);
    }
}
