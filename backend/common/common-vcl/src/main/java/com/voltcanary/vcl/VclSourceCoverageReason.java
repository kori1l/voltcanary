package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Reasons the telemetry owner can supply; captured-cut rejection belongs to the reader. */
public enum VclSourceCoverageReason {
    PROOF_UNAVAILABLE,
    JOURNAL_UNAVAILABLE,
    GENERATION_CHANGED,
    SOURCE_GAP,
    CONTRADICTORY_OBSERVATION;

    @JsonCreator
    public static VclSourceCoverageReason fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Coverage reason is required");
        }
        return valueOf(value);
    }
}
