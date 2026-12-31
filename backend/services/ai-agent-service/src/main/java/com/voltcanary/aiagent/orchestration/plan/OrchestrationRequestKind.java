package com.voltcanary.aiagent.orchestration.plan;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.voltcanary.aiagent.domain.ConversationMessageKind;

/** Closed persisted protocol vocabulary, independent of plan and action lifecycles. */
public enum OrchestrationRequestKind {
    TURN,
    CONFIRMATION,
    CONTROL,
    REQUIREMENTS_ANSWER;

    @JsonCreator
    public static OrchestrationRequestKind fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Protocol selection is required");
        }
        return valueOf(value);
    }

    public static OrchestrationRequestKind fromStored(String value) {
        try {
            return fromWire(value);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalStateException("Invalid persisted OrchestrationRequestKind", invalid);
        }
    }

    public ConversationMessageKind messageKind() {
        return switch (this) {
            case TURN, REQUIREMENTS_ANSWER -> ConversationMessageKind.INPUT;
            case CONFIRMATION -> ConversationMessageKind.CONFIRMATION;
            case CONTROL -> ConversationMessageKind.CONTROL;
        };
    }
}
