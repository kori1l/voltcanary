package com.voltcanary.analytics.anomaly;

import java.time.Duration;

public final class ConfiguredRulePolicy {

    public static final Duration DEFAULT_PREVIEW_RANGE = Duration.ofHours(24);
    public static final int MAX_PREVIEW_EVIDENCE = 20;
    public static final int MIN_GROWTH_POINTS = 4;
    public static final int MIN_LONG_RUN_POINTS = 8;
    public static final int MIN_HIGH_RUN_MATCHES = 4;
    public static final int WINDOW_HALVES = 2;
    public static final double DEFAULT_GROWTH_MULTIPLIER = 1.15;
    public static final double HIGH_RUN_PERCENTILE = 0.90;
    public static final double CRITICAL_SCORE = 90;
    public static final double HIGH_SCORE = 70;
    public static final double WARNING_SCORE = 40;
    public static final double INFO_SCORE = 15;

    private ConfiguredRulePolicy() {}
}
