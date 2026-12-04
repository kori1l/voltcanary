package com.voltcanary.device.configurable.domain;

import java.time.Duration;

/** Owning review admission and lease policies, independent of import or receipt retention. */
public final class NativeReviewLimits {

    public static final int MAX_ACTIVE_COLLECTION_REVIEWS = 100;
    public static final int MAX_ACTIVE_ROW_REVIEWS = 100;
    public static final int MAX_ACTIVE_SCHEMA_MIGRATION_REVIEWS = 100;
    public static final Duration TTL = Duration.ofMinutes(15);
    public static final long INITIAL_REVISION = 1L;

    private NativeReviewLimits() {}
}
