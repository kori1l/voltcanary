package com.voltcanary.common.security;

/** The current signed worker protocol, independent of user actions or resource permissions. */
public enum VclWorkerOperation {
    SOURCE_CAPTURE,
    SOURCE_OBSERVATIONS,
    SOURCE_COVERAGE,
    SOURCE_COVERAGE_SEARCH,
    DATASET_DESCRIPTION,
    DATASET_ASOF_MANIFEST,
    DATASET_ASOF,
    DATASET_ASOF_SPLIT,
    GRANT_DESCRIPTION,
    EVIDENCE_POLICY,
    SPATIAL_CIRCLE,
    WINDOW_ALERT_EFFECT,
    WINDOW_ALERT_RECEIPT,
    WINDOW_ALERT_SETTLEMENT;

    public static VclWorkerOperation fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Worker operation is required");
        }
        return valueOf(value);
    }
}
