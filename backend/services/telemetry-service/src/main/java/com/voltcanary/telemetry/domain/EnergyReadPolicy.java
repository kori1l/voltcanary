package com.voltcanary.telemetry.domain;

import java.time.Duration;

/** Bounds of the canonical energy read workflow, shared by admission, SQL and metadata. */
public final class EnergyReadPolicy {

    public static final Duration OWNER_READ_BUDGET = Duration.ofSeconds(3);
    public static final Duration QUERY_TIMEOUT = Duration.ofSeconds(3);
    public static final Duration BOUNDARY_PADDING = Duration.ofDays(1);
    public static final Duration MAX_INTERVAL_DURATION = Duration.ofDays(31);
    public static final int MAX_RAW_SAMPLES = 500_000;
    public static final int OVERFLOW_ROWS = 1;
    public static final int MAX_CANONICAL_RANGES = 10_000;
    public static final int MAX_BATCH_INTERVALS = 64;
    public static final int MIN_BATCH_INTERVALS = 1;
    public static final int MAX_INTERVAL_KEY_LENGTH = 100;
    public static final int MAX_INTERVAL_DEVICES = 50;

    private EnergyReadPolicy() {}
}
