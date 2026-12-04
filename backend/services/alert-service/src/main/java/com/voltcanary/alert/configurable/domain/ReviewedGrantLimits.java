package com.voltcanary.alert.configurable.domain;

import java.time.Duration;

public final class ReviewedGrantLimits {

    public static final Duration POLL_RETRY_AFTER = Duration.ofSeconds(2);
    public static final int MAX_IDEMPOTENCY_KEY_CODE_POINTS = 160;
    public static final int MAX_SCOPE_RESOURCES = 16;
    public static final int MAX_RESOURCE_FIELDS = 64;
    public static final int MAX_RETENTION_DAYS = 30;
    public static final int MAX_OBSERVATION_REFERENCES = 100;
    public static final int MIN_EXPIRY_YEAR = 1;
    public static final int MAX_EXPIRY_YEAR = 9999;
    public static final int NANOS_PER_MICROSECOND = 1000;
    public static final int MAX_ACTIVE_GRANT_REVIEWS = 100;
    public static final int MAX_ACTIVE_POLICY_REVIEWS = 100;
    public static final int MAX_POLICIES_PER_ACCOUNT = 1000;
    public static final Duration REVIEW_TTL = Duration.ofMinutes(15);
    public static final Duration MAX_GRANT_TTL = Duration.ofDays(30);
    public static final long INITIAL_GRANT_EPOCH = 1L;
    public static final long INITIAL_POLICY_REVISION = 1L;

    private ReviewedGrantLimits() {}
}
