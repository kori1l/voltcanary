package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Explicit user operations accepted by the orchestration control endpoint. */
public enum ControlAction {
    CANCEL,
    RESUME,
    RETRY;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static ControlAction fromWire(String value) {
        return valueOf(value);
    }
}
