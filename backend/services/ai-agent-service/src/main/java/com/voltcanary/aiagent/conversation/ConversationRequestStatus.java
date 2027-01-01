package com.voltcanary.aiagent.conversation;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Closed persisted protocol vocabulary, independent of plan and action lifecycles. */
public enum ConversationRequestStatus {
    PENDING,
    COMPLETED,
    FAILED,
    UNKNOWN;

    @JsonCreator
    public static ConversationRequestStatus fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Protocol selection is required");
        }
        return valueOf(value);
    }

    public static ConversationRequestStatus fromStored(String value) {
        try {
            return fromWire(value);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalStateException("Invalid persisted ConversationRequestStatus", invalid);
        }
    }
}
