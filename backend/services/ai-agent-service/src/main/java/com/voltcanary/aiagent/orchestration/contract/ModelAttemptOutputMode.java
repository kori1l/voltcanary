package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Reserved output kind; embedding receipts are outside canonical proposal-format admission. */
public enum ModelAttemptOutputMode {
    NATIVE_TOOLS,
    STRICT_JSON,
    JSON_TEXT,
    EMBEDDING;

    public static ModelAttemptOutputMode fromModelCall(ModelOutputMode mode) {
        return switch (mode) {
            case NATIVE_TOOLS -> NATIVE_TOOLS;
            case STRICT_JSON -> STRICT_JSON;
            case JSON_TEXT -> JSON_TEXT;
        };
    }

    public ModelOutputMode modelCallMode() {
        return switch (this) {
            case NATIVE_TOOLS -> ModelOutputMode.NATIVE_TOOLS;
            case STRICT_JSON -> ModelOutputMode.STRICT_JSON;
            case JSON_TEXT -> ModelOutputMode.JSON_TEXT;
            case EMBEDDING -> throw new IllegalStateException(
                "Embedding receipts cannot enter a proposal exchange"
            );
        };
    }

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static ModelAttemptOutputMode fromWire(String value) {
        return valueOf(value);
    }
}
