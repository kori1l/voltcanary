package com.voltcanary.aiagent.model;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Outcome of preparing a reviewed plan, separate from executing it. */
public enum PlanningStatus {
    READY,
    NEEDS_INPUT,
    FAILED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static PlanningStatus fromWire(String value) {
        return valueOf(value);
    }
}
