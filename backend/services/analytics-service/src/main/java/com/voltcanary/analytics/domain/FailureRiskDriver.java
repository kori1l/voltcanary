package com.voltcanary.analytics.domain;

import java.util.Objects;

/** Exact five-field inference evidence, including finite numeric values and explicit direction. */
public record FailureRiskDriver(
    String feature,
    Double value,
    Double weight,
    Double contribution,
    RiskDriverDirection direction
) {
    public FailureRiskDriver {
        if (feature == null || feature.isBlank()) {
            throw new IllegalArgumentException("Risk driver feature is required");
        }
        Objects.requireNonNull(direction, "Risk driver direction is required");
        requireFinite(value);
        requireFinite(weight);
        requireFinite(contribution);
    }

    private static void requireFinite(Double value) {
        if (value == null || !Double.isFinite(value)) {
            throw new IllegalArgumentException("Risk driver value must be finite");
        }
    }
}
