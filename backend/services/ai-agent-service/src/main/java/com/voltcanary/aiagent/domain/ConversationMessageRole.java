package com.voltcanary.aiagent.conversation;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;

/** Persisted journal roles are narrower than provider chat roles. */
public enum ConversationMessageRole {
    USER("user"),
    ASSISTANT("assistant");

    private final String wireValue;

    ConversationMessageRole(String wireValue) {
        this.wireValue = wireValue;
    }

    @JsonValue
    public String wireValue() {
        return wireValue;
    }

    @JsonCreator
    public static ConversationMessageRole fromWire(String value) {
        return Arrays.stream(values())
            .filter(role -> role.wireValue.equals(value))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("Unsupported conversation role"));
    }
}
