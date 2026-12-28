package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** State of one orchestration step, independent of reviewed action receipts. */
public enum StepStatus {
    BLOCKED,
    READY,
    PREPARING,
    WAITING_INPUT,
    WAITING_CONFIRMATION,
    WAITING_DATA,
    EXECUTING,
    SUCCEEDED,
    FAILED,
    UNKNOWN,
    SUPERSEDED,
    CANCELLED;

    public boolean hasImmutableExecution() {
        return this == SUCCEEDED || this == EXECUTING || this == UNKNOWN;
    }

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static StepStatus fromWire(String value) {
        return valueOf(value);
    }
}
