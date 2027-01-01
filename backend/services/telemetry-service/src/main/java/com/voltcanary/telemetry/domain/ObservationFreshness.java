package com.voltcanary.telemetry.domain;

import java.time.Instant;

public record ObservationFreshness(
    Instant evaluatedAt,
    Instant lastStoredReceiptAt,
    Instant lastDeviceObservationAt,
    Instant lastServerObservationAt,
    Instant lastPollAt
) {}
