package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Source of the current plan focus. */
public enum FocusOrigin {
    USER_SELECTION,
    ACTIVE_PLAN,
    RECENT_RESULT,
    NONE;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static FocusOrigin fromWire(String value) {
        return valueOf(value);
    }
}
