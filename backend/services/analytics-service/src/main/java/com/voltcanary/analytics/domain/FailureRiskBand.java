package com.voltcanary.analytics.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Failure probability band, independent of inference and deterministic risk policies. */
public enum FailureRiskBand {
    LOW,
    MEDIUM,
    HIGH,
    CRITICAL;

    @JsonCreator
    public static FailureRiskBand fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Failure risk band is required");
        }
        return valueOf(value);
    }
}
