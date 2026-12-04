package com.voltcanary.aiagent.model;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Journal state of one reviewed action, including actions not yet completed. */
public enum ActionExecutionStatus {
    READY,
    RUNNING,
    SUCCESS,
    FAILED,
    UNKNOWN;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static ActionExecutionStatus fromWire(String value) {
        return valueOf(value);
    }
}
