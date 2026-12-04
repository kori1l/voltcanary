package com.voltcanary.device.configurable.adapter;

/** Bounds and versioned envelopes of the owning schema migration workflow. */
final class NativeSchemaMigrationLimits {

    static final int MAX_IDEMPOTENCY_KEY_CHARACTERS = 160;
    static final int MAX_REQUEST_BYTES = 1_048_576;
    static final int MAX_ROWS = 10_000;
    static final int OVERFLOW_PROBE_ROWS = 1;
    static final int SCAN_ROW_LIMIT = MAX_ROWS + OVERFLOW_PROBE_ROWS;
    static final int REFERENCE_BATCH_ROWS = 500;
    static final int MAX_REPORTED_ERRORS = 100;
    static final long PREPARED_REVIEW_REVISION = 2L;
    static final int PREPARATION_FIELD_COUNT = 3;
    static final int ARCHIVE_CONFIRMATION_FIELD_COUNT = 4;
    static final int MATCHED_HEAD_COUNT = 1;
    static final int PLAN_HEADER_INDEX = 0;
    static final int PLAN_HEADER_ENTRIES = 1;
    static final String PLAN_PROFILE = "native-schema-migration-1";
    static final String ARCHIVE_PROFILE = "native-schema-archive-1";
    static final String REVIEW_DIGEST_PROFILE = "native-schema-migration-review-1";

    private NativeSchemaMigrationLimits() {}
}
