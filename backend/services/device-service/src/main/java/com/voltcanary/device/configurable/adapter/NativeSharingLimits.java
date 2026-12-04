package com.voltcanary.device.configurable.adapter;

import java.time.Duration;

/** Independent grant/review admission and persistence policies. */
final class NativeSharingLimits {

    static final int MAX_PREPARED_REVIEWS = 100;
    static final int MAX_ACTIVE_GRANTS = 1000;
    static final int GRANT_OVERFLOW_ROWS = MAX_ACTIVE_GRANTS + 1;
    static final int MAX_POLICY_BYTES = 65536;
    static final int MAX_IDEMPOTENCY_KEY_CHARACTERS = 160;
    static final int SHA256_HEX_CHARACTERS = 64;
    static final long REVIEW_REVISION = 1;
    static final long INITIAL_GRANT_REVISION = 1;
    static final long REVOKED_GRANT_REVISION = 2;
    static final long ASSOCIATION_REVISION_STEP = 1;
    static final Duration REVIEW_LIFETIME = Duration.ofSeconds(900);

    private NativeSharingLimits() {}
}
