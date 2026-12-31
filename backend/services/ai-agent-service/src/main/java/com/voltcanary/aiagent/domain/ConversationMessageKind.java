package com.voltcanary.aiagent.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Closed persisted protocol vocabulary, independent of plan and action lifecycles. */
public enum ConversationMessageKind {
    INPUT,
    REPLY,
    CONFIRMATION,
    CONTROL,
    EXECUTION;

    public ConversationMessageRole role() {
        return switch (this) {
            case REPLY, EXECUTION -> ConversationMessageRole.ASSISTANT;
            case INPUT, CONFIRMATION, CONTROL -> ConversationMessageRole.USER;
        };
    }

    @JsonCreator
    public static ConversationMessageKind fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Protocol selection is required");
        }
        return valueOf(value);
    }

    public static ConversationMessageKind fromStored(String value) {
        try {
            return fromWire(value);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalStateException("Invalid persisted ConversationMessageKind", invalid);
        }
    }
}
