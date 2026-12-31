package com.voltcanary.analytics.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Inference-service risk levels, independent of deterministic analytics scoring. */
public enum MlInferenceRiskLevel {
    LOW,
    MEDIUM,
    HIGH,
    CRITICAL;

    @JsonCreator
    public static MlInferenceRiskLevel fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("MlInferenceRiskLevel is required");
        }
        return valueOf(value);
    }
}
