package com.voltcanary.telemetry.dto;

import java.time.Instant;

public record ObservationFreshness(
    Instant evaluatedAt,
    Instant lastStoredReceiptAt,
    Instant lastDeviceObservationAt,
    Instant lastServerObservationAt,
    Instant lastPollAt
) {}
