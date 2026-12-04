package com.voltcanary.common.web;

import java.time.Duration;

/** Admission budget for the typed internal dashboard owner-read protocol. */
public final class DashboardReadPolicy {

    public static final int MAX_DETAIL_DEVICES = 50;
    public static final int MAX_SERIES = 192;
    public static final int MAX_METRICS = 24;
    public static final int MIN_ROWS = 1;
    public static final int MAX_ROWS = 50;
    public static final int MIN_OFFSET = 0;
    public static final int MAX_OFFSET = 1_000_000;
    public static final Duration MAX_TIME_RANGE = Duration.ofDays(31);

    private DashboardReadPolicy() {}
}
