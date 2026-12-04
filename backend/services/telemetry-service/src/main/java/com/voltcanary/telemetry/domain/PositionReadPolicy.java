package com.voltcanary.telemetry.domain;

import java.time.Duration;

/** Owner position read and truncation budgets, independent of device connectivity. */
public final class PositionReadPolicy {

    public static final Duration STALE_AFTER = Duration.ofSeconds(30);
    public static final Duration FLEET_TRACK_WINDOW = Duration.ofMinutes(15);
    public static final Duration MAX_HISTORY_RANGE = Duration.ofHours(24);
    public static final int LATEST_ROWS = 1;
    public static final int MAX_HISTORY_POINTS = 1000;
    private static final int TRUNCATION_PROBE_ROWS = 1;
    public static final int HISTORY_PROBE_POINTS = MAX_HISTORY_POINTS + TRUNCATION_PROBE_ROWS;

    private PositionReadPolicy() {}
}
