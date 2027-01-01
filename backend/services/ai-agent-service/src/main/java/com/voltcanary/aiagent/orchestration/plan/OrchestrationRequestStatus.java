package com.voltcanary.aiagent.orchestration.plan;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Closed persisted protocol vocabulary, independent of plan and action lifecycles. */
public enum OrchestrationRequestStatus {
    PENDING,
    COMPLETED,
    UNKNOWN;

    @JsonCreator
    public static OrchestrationRequestStatus fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Protocol selection is required");
        }
        return valueOf(value);
    }

    public static OrchestrationRequestStatus fromStored(String value) {
        try {
            return fromWire(value);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalStateException(
                "Invalid persisted OrchestrationRequestStatus",
                invalid
            );
        }
    }
}
