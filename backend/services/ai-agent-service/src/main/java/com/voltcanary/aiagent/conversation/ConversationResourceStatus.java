package com.voltcanary.aiagent.conversation;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Availability of the selected review, independent of request completion. */
public enum ConversationResourceStatus {
    NONE,
    EXPIRED,
    AVAILABLE,
    UNAVAILABLE;

    @JsonCreator
    public static ConversationResourceStatus fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Resource status is required");
        }
        return valueOf(value);
    }
}
