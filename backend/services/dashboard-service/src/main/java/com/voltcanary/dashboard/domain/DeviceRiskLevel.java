package com.voltcanary.dashboard.domain;

import com.fasterxml.jackson.databind.JsonNode;

/** Levels of the stored risk evidence that the analytics service reports. */
public enum DeviceRiskLevel {
    HIGH,
    CRITICAL,
    /** No usable score; the absence of a risk record does not mean that a device is healthy. */
    UNKNOWN;

    public boolean matches(JsonNode level) {
        return name().equals(level.asText());
    }
}
