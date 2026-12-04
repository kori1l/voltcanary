package com.voltcanary.device.configurable.adapter;

/** Bounds of retained native schema and generation reads. */
final class NativeHistoryReadLimits {

    static final int MAX_SCHEMA_BYTES = 1_048_576;
    static final int MIN_GENERATION_PAGE_ROWS = 1;
    static final int MAX_GENERATION_PAGE_ROWS = 100;
    static final int NEXT_PAGE_PROBE_ROWS = 1;
    static final int MAX_SELECTED_FIELDS = 64;
    static final int QUERY_TIMEOUT_SECONDS = 2;

    private NativeHistoryReadLimits() {}
}
