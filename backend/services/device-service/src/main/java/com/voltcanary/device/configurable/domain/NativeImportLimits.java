package com.voltcanary.device.configurable.domain;

import com.voltcanary.vcl.VclImportMode;
import com.voltcanary.vcl.VclImportProfile;
import java.time.Duration;

/** Admission, advertised capabilities and persisted import plans use the same budgets. */
public final class NativeImportLimits {

    public static final int BATCH_DATA_VERSION_STEP = 1;
    public static final int INITIAL_PROGRESS_REVISION = 1;
    public static final int PROGRESS_REVISION_STEP = 1;
    public static final int NO_COMMITTED_ROWS = 0;
    public static final int PENDING_IMPORT_BATCH_SIZE = 20;
    public static final int FIRST_ACCOUNT_JOB_RANK = 1;
    public static final String CANCELLED_BY_ACTOR = "CANCELLED_BY_ACTOR";
    public static final int MAX_SOURCE_BYTES = 1_048_576;
    public static final int MAX_PLAN_BYTES = 16 * 1_048_576;
    public static final int MAX_REPLACEMENT_ROWS = 500;
    public static final int MAX_CHUNKED_ROWS = 10_000;
    public static final int CHUNK_ROWS = 100;
    public static final int MAX_DISPLAYED_ERRORS = 100;
    public static final int MAX_REFERENCE_OWNERS = 32;
    public static final int MAX_REFERENCE_KEYS = 2_048;
    public static final int REFERENCE_LOOKUP_BATCH_SIZE = 500;
    public static final int MAX_REFERENCE_LOOKUP_ROUNDS = 4;
    public static final int MAX_ACTIVE_IMPORTS = 100;
    public static final int MAX_ACTIVE_ARTIFACTS = 100;
    public static final Duration ARTIFACT_TTL = Duration.ofMinutes(30);
    public static final int MAX_CHUNK_PAGE_SIZE = 20;
    public static final int BEFORE_FIRST_CHUNK = -1;
    public static final int MAX_PLAN_STRING_LENGTH = 1_048_576;

    public static final String REPLACEMENT_PROFILE = "native-generation-replace-1";
    public static final int PLAN_HEADER_INDEX = 0;
    public static final int OVERFLOW_PROBE_ROWS = 1;
    public static final int REPLACEMENT_SCAN_ROWS = MAX_REPLACEMENT_ROWS + OVERFLOW_PROBE_ROWS;

    public static int maxRows(VclImportMode mode) {
        return switch (mode) {
            case ATOMIC_INSERT, ATOMIC_UPSERT -> VclImportProfile.MAX_ATOMIC_ROWS;
            case STAGED_REPLACE -> MAX_REPLACEMENT_ROWS;
            case CHUNKED_UPSERT -> MAX_CHUNKED_ROWS;
        };
    }

    private NativeImportLimits() {}
}
