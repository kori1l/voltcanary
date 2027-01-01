package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Journal/preview metadata supplies no source completeness statement. */
public enum VclJournalCoverage {
    UNKNOWN;

    @JsonCreator
    public static VclJournalCoverage fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Journal coverage is required");
        }
        return valueOf(value);
    }
}
