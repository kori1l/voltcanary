package com.voltcanary.telemetry.domain;

/** How display points of a metric were chosen from its stored values. */
public enum DisplayAggregation {
    MIN_MAX_ENVELOPE,
    MEASURED_STATES,
}
