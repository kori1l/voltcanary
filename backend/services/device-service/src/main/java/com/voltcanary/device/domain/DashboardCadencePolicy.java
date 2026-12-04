package com.voltcanary.device.domain;

import java.time.Duration;
import java.util.List;

/** Source-configuration cadence fields and supported interval range for dashboard metadata. */
public final class DashboardCadencePolicy {

    public static final Duration MAX_INTERVAL = Duration.ofDays(1);
    public static final long MIN_INTERVAL_SECONDS = 1L;
    public static final long MIN_INTERVAL_MILLIS = 1L;
    public static final long MILLIS_PER_SECOND = Duration.ofSeconds(1).toMillis();
    public static final List<String> SECONDS_FIELDS = List.of(
        "expectedIntervalSeconds",
        "samplingIntervalSeconds"
    );
    public static final List<String> MILLIS_FIELDS = List.of(
        "pollIntervalMs",
        "samplingIntervalMs",
        "intervalMillis"
    );

    private DashboardCadencePolicy() {}
}
