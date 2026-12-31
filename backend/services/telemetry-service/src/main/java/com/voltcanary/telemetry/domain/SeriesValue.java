package com.voltcanary.telemetry.domain;

import java.time.Instant;

public record SeriesValue(Instant recordedAt, double value) {}
