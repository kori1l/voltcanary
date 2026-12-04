package com.voltcanary.telemetry.variable.domain;

import java.time.Duration;

public final class VariableSeriesPolicy {

    public static final Duration MAX_RANGE = Duration.ofDays(31);
    public static final int MIN_PAGE_ROWS = 1;
    public static final int MAX_PAGE_ROWS = 2000;
    public static final int MAX_AGGREGATION_BUCKETS = 2000;
    public static final long RAW_BUCKET_SECONDS = 0L;
    public static final int NEXT_PAGE_PROBE_ROWS = 1;
    public static final int LATEST_ROWS = 1;
    public static final int RAW_SAMPLE_COUNT = 1;
    public static final int LINEAGE_ROWS = 100;
    public static final int DISPLAY_BUCKETS = 200;
    public static final int LAST_DISPLAY_BUCKET = DISPLAY_BUCKETS - 1;
    public static final int DISPLAY_SCAN_ROWS = DISPLAY_BUCKETS + NEXT_PAGE_PROBE_ROWS;
    public static final long MIN_RANGE_SECONDS = 1L;
    public static final Duration DISPLAY_GAP = Duration.ofSeconds(900);
    public static final String DISPLAY_GAP_POLICY = "UNFILLED_GAPS_OVER_900_SECONDS";

    private VariableSeriesPolicy() {}
}
