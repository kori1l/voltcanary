package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum VclSourceCoverageStatus {
    UNKNOWN,
    COVERED;

    @JsonCreator
    public static VclSourceCoverageStatus fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Coverage status is required");
        }
        return valueOf(value);
    }
}
