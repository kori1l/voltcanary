package com.voltcanary.analytics.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Closed prediction status returned by the ML inference service. */
public enum MlInferenceStatus {
    BASELINE_HEURISTIC,
    TRAINED_MODEL,
    FEATURE_SCHEMA_MISMATCH,
    FEATURES_UNAVAILABLE,
    INSUFFICIENT_DATA,
    MODEL_UNAVAILABLE,
    MODEL_INCOMPATIBLE,
    INSUFFICIENT_LABELS;

    @JsonCreator
    public static MlInferenceStatus fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("MlInferenceStatus is required");
        }
        return valueOf(value);
    }
}
