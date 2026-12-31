package com.voltcanary.dashboard.domain;

import com.fasterxml.jackson.databind.JsonNode;

/** Coverage states exposed by dashboard business reads. */
public enum DashboardCoverage {
    COMPLETE,
    PARTIAL,
    UNKNOWN,
    MIXED_CURRENCY;

    public static DashboardCoverage of(double measured, double expected) {
        if (measured == 0) {
            return UNKNOWN;
        }
        return measured < expected ? PARTIAL : COMPLETE;
    }

    public boolean matches(JsonNode value) {
        return value != null && value.isTextual() && name().equals(value.textValue());
    }
}
