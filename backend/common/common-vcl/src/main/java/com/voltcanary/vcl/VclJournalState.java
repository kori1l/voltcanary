package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Local capture readiness, independent of durable receipts, coverage and evaluator readiness. */
public enum VclJournalState {
    DISABLED,
    SCHEMA_PENDING,
    AWAITING_INPUT,
    INPUT_PENDING,
    READY;

    @JsonCreator
    public static VclJournalState fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Journal state is required");
        }
        return valueOf(value);
    }
}
