package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Completeness of a bounded assistant context or dialogue projection. */
public enum ContextCompleteness {
    COMPLETE,
    PARTIAL;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static ContextCompleteness fromWire(String value) {
        return valueOf(value);
    }
}
