package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Role in the assistant's projected dialogue, distinct from persisted lowercase roles. */
public enum DialogueMessageRole {
    USER,
    ASSISTANT;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static DialogueMessageRole fromWire(String value) {
        return valueOf(value);
    }
}
