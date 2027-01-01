package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum VclObservationTruncationReason {
    PAGE_ROWS,
    PAGE_BYTES;

    @JsonCreator
    public static VclObservationTruncationReason fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Truncation reason is required");
        }
        return valueOf(value);
    }
}
