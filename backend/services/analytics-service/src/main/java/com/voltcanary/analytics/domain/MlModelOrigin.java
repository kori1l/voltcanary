package com.voltcanary.analytics.domain;

/** Published provenance category, independent of model family and lifecycle status. */
public enum MlModelOrigin {
    TRAINED,
    DEMO,
    SYSTEM_HEURISTIC,
}
