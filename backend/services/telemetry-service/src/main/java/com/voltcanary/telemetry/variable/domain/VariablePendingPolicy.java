package com.voltcanary.telemetry.variable.domain;

public final class VariablePendingPolicy {

    public static final int CAPACITY_GUARD_ID = 1;
    public static final int INITIAL_ATTEMPTS = 0;
    public static final int MAX_ATTEMPTS = 30;
    public static final int RETRY_BATCH_ROWS = 50;
    public static final long RETRY_INTERVAL_MILLIS = 15_000L;
    public static final int DEFAULT_CAPACITY = 10_000;
    public static final int MIN_CAPACITY = 1;
    public static final long MIN_BUNDLE_GENERATION = 1L;
    public static final String INPUT_DIGEST_PATTERN = "[a-f0-9]{64}";
    public static final String DEAD_LETTER_CLASSIFICATION = "processing_bundle_unavailable";

    private VariablePendingPolicy() {}
}
