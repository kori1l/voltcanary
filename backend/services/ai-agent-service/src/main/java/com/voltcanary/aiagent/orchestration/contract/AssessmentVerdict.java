package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Independent assessment's closed verdict vocabulary. */
public enum AssessmentVerdict {
    SATISFIED,
    REJECTED,
    UNCERTAIN;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static AssessmentVerdict fromWire(String value) {
        return valueOf(value);
    }
}
