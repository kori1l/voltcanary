package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Whether a retained requirement still needs work or has an immutable disposition. */
public enum GoalDisposition {
    PENDING,
    VERIFIED,
    SUPERSEDED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static GoalDisposition fromWire(String value) {
        return valueOf(value);
    }
}
