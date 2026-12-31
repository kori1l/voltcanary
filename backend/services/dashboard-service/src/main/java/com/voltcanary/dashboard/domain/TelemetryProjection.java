package com.voltcanary.dashboard.domain;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;

/** Parts of the telemetry answer that a widget needs. */
public enum TelemetryProjection {
    LATEST,
    QUALITY,
    SERIES,
    SUMMARIES;

    @JsonValue
    public String wireValue() {
        return name().toLowerCase(Locale.ROOT);
    }
}
