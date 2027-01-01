package com.voltcanary.telemetry.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Reads of several devices or series that another service needs for one decision. */
public final class TelemetryBatchRequests {

    private TelemetryBatchRequests() {}

    /** Without a start and an end the whole stored history is searched for metric names. */
    public record Metrics(List<UUID> deviceIds, Instant from, Instant to) {}

    public record Readings(List<Series> series, Instant from, Instant to) {}

    public record Series(UUID deviceId, String metric) {}
}
