package com.voltcanary.telemetry.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Stored facts for the half-open interval [from, to). Sources and units are never combined. */
public record IntervalEvidence(
    UUID deviceId,
    String metric,
    Instant from,
    Instant to,
    Instant evaluatedAt,
    Double threshold,
    List<Series> series,
    boolean truncated
) {
    public record Point(double value, Instant recordedAt) {}

    public record Gap(Instant from, Instant to) {}

    public record Exceedance(long count, Instant firstAt, Instant lastAt) {}

    public record Series(
        String sourceId,
        String unit,
        long count,
        long rejected,
        Point first,
        Point minimum,
        Point maximum,
        Point last,
        Gap longestGap,
        Exceedance above
    ) {}
}
