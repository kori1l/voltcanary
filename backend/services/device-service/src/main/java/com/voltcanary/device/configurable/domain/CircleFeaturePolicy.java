package com.voltcanary.device.configurable.domain;

/** Owner lifecycle and discovery quotas, independent of geometry and analytical snapshot budgets. */
public final class CircleFeaturePolicy {

    public static final int DEFAULT_PAGE_SIZE = 25;
    public static final int MAX_PAGE_SIZE = 100;
    public static final int OVERFLOW_PROBE_ROWS = 1;
    public static final int MAX_REVISIONS = 128;
    public static final long UNCREATED_REVISION = 0L;
    public static final long REVISION_STEP = 1L;
    public static final int MAX_ACCOUNT_FEATURES = 1024;

    private CircleFeaturePolicy() {}
}
