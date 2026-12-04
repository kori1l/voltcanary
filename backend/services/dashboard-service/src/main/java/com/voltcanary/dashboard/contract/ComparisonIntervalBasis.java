package com.voltcanary.dashboard.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Provenance of a resolved comparison interval. */
public enum ComparisonIntervalBasis {
    NONE,
    PREVIOUS_EQUAL_DURATION,
    MANUAL_EXPLICIT_INTERVAL;

    @JsonCreator
    public static ComparisonIntervalBasis fromWire(String value) {
        return valueOf(value);
    }
}
