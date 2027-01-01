package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Captured timestamps alone do not qualify event-time coverage. */
public enum VclJournalTimeProvenance {
    UNQUALIFIED;

    @JsonCreator
    public static VclJournalTimeProvenance fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Journal time provenance is required");
        }
        return valueOf(value);
    }
}
