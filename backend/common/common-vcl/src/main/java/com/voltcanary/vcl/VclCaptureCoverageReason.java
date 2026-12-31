package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Reader result vocabulary including its independent captured-cut restriction. */
public enum VclCaptureCoverageReason {
    PROOF_UNAVAILABLE,
    JOURNAL_UNAVAILABLE,
    GENERATION_CHANGED,
    SOURCE_GAP,
    CONTRADICTORY_OBSERVATION,
    PROOF_OUTSIDE_CAPTURED_CUT;

    public static VclCaptureCoverageReason fromOwner(VclSourceCoverageReason reason) {
        return switch (reason) {
            case PROOF_UNAVAILABLE -> PROOF_UNAVAILABLE;
            case JOURNAL_UNAVAILABLE -> JOURNAL_UNAVAILABLE;
            case GENERATION_CHANGED -> GENERATION_CHANGED;
            case SOURCE_GAP -> SOURCE_GAP;
            case CONTRADICTORY_OBSERVATION -> CONTRADICTORY_OBSERVATION;
        };
    }

    @JsonCreator
    public static VclCaptureCoverageReason fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Capture coverage reason is required");
        }
        return valueOf(value);
    }
}
