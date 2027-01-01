package com.voltcanary.analytics.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Stored analytics outcome: inference result, local availability, or a separate shadow trace. */
public enum PredictionStatus {
    BASELINE_HEURISTIC,
    TRAINED_MODEL,
    FEATURE_SCHEMA_MISMATCH,
    FEATURES_UNAVAILABLE,
    INSUFFICIENT_DATA,
    MODEL_UNAVAILABLE,
    MODEL_INCOMPATIBLE,
    INSUFFICIENT_LABELS,
    DISABLED,
    CANARY_NOT_INCLUDED,
    INCOMPATIBLE_MODEL,
    SUPPRESSED_MAINTENANCE,
    UNAVAILABLE,
    AVAILABLE,
    SHADOW;

    public static PredictionStatus fromInference(MlInferenceStatus status) {
        return switch (status) {
            case BASELINE_HEURISTIC -> BASELINE_HEURISTIC;
            case TRAINED_MODEL -> TRAINED_MODEL;
            case FEATURE_SCHEMA_MISMATCH -> FEATURE_SCHEMA_MISMATCH;
            case FEATURES_UNAVAILABLE -> FEATURES_UNAVAILABLE;
            case INSUFFICIENT_DATA -> INSUFFICIENT_DATA;
            case MODEL_UNAVAILABLE -> MODEL_UNAVAILABLE;
            case MODEL_INCOMPATIBLE -> MODEL_INCOMPATIBLE;
            case INSUFFICIENT_LABELS -> INSUFFICIENT_LABELS;
        };
    }

    public static PredictionStatus fromAvailability(PredictionAvailability availability) {
        return switch (availability) {
            case DISABLED -> DISABLED;
            case CANARY_NOT_INCLUDED -> CANARY_NOT_INCLUDED;
            case INCOMPATIBLE_MODEL -> INCOMPATIBLE_MODEL;
            case SUPPRESSED_MAINTENANCE -> SUPPRESSED_MAINTENANCE;
            case UNAVAILABLE -> UNAVAILABLE;
            case AVAILABLE -> AVAILABLE;
        };
    }

    @JsonCreator
    public static PredictionStatus fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("PredictionStatus is required");
        }
        return valueOf(value);
    }
}
