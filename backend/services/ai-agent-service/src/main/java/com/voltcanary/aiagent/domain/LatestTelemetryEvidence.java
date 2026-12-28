package com.voltcanary.aiagent.domain;

import java.time.Instant;
import java.util.UUID;

/** A measured owner read as of an explicit time; a replay is not a new observation. */
public record LatestTelemetryEvidence(
    UUID deviceId,
    Availability status,
    String metric,
    Double value,
    String unit,
    Instant observedAt,
    Instant asOf,
    Long ageSeconds,
    Freshness freshness
) {
    public enum Availability {
        AVAILABLE,
        NO_DATA,
    }

    public enum Freshness {
        FRESH,
        STALE,
        FUTURE,
    }
}
