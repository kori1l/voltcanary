package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Canonical proposal formats admitted by model routing. */
public enum ModelOutputMode {
    NATIVE_TOOLS,
    STRICT_JSON,
    JSON_TEXT;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static ModelOutputMode fromWire(String value) {
        return valueOf(value);
    }
}
