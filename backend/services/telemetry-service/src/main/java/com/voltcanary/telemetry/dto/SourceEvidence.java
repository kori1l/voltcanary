package com.voltcanary.telemetry.dto;

import com.voltcanary.common.events.telemetry.ObservationClock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Latest live readings stored for one exact source revision. An empty list proves nothing arrived. */
public record SourceEvidence(
    UUID deviceId,
    UUID dataSourceId,
    String configVersion,
    Instant evaluatedAt,
    List<Reading> readings
) {
    public record Reading(
        String metric,
        double value,
        String unit,
        Instant recordedAt,
        Instant receivedAt,
        ObservationClock clock
    ) {}
}
