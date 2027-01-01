package com.voltcanary.telemetry.domain;

import com.voltcanary.common.events.telemetry.ObservationClock;
import java.time.Instant;

/** One accepted live value of a source revision. */
public record SourceReading(
    String metric,
    double value,
    String unit,
    Instant recordedAt,
    Instant receivedAt,
    ObservationClock clock
) {}
