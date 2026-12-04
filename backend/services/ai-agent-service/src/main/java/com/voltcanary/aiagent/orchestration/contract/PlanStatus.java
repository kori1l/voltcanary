package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Durable orchestration plan states defined by the assistant protocol. */
public enum PlanStatus {
    ACTIVE,
    WAITING_INPUT,
    WAITING_CONFIRMATION,
    WAITING_DATA,
    PAUSED,
    FAILED,
    CANCELLED,
    SUCCEEDED,
    EXPIRED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static PlanStatus fromWire(String value) {
        return valueOf(value);
    }
}
