package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Kind of message exposed in an assistant dialogue projection. */
public enum DialogueMessageKind {
    INPUT,
    QUESTION,
    REPLY,
    EXECUTION_RESULT;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static DialogueMessageKind fromWire(String value) {
        return valueOf(value);
    }
}
