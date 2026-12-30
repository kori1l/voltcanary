package com.voltcanary.alert.domain;

import java.time.Duration;

public final class AlertRulePolicy {

    public static final int MAX_NAME_LENGTH = 160;
    public static final int MAX_DESCRIPTION_LENGTH = 1000;
    public static final int MAX_DEVICE_TYPE_LENGTH = 100;
    public static final int MAX_METRIC_LENGTH = 120;
    public static final int MAX_UNIT_LENGTH = 32;
    public static final int DEFAULT_COOLDOWN_SECONDS = 900;
    public static final int DEFAULT_DEDUPLICATION_WINDOW_SECONDS = 900;
    public static final int MAX_PAGE_SIZE = 100;
    public static final int FIRST_PAGE = 0;
    public static final int MIN_PAGE_SIZE = 1;
    public static final int INITIAL_VERSION = 1;
    public static final int MIN_INTERVAL_SECONDS = 1;
    public static final int MAX_REQUEST_KEY_CHARACTERS = 200;
    public static final int MAX_VARIABLE_LIVE_AGE_SECONDS = 86400;
    public static final Duration METADATA_CONNECT_TIMEOUT = Duration.ofSeconds(2);
    public static final Duration METADATA_READ_TIMEOUT = Duration.ofSeconds(3);
    public static final String ALL_FILTER = "all";

    private AlertRulePolicy() {}
}
