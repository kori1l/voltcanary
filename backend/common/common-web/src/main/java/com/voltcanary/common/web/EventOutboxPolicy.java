package com.voltcanary.common.web;

import java.time.Duration;

/** Shared event publication and fencing policy. */
public final class EventOutboxPolicy {

    public static final int INITIAL_ATTEMPTS = 0;
    public static final int CLAIMED_ROW_COUNT = 1;
    public static final int OLDEST_PENDING_ROW_COUNT = 1;
    public static final int CLAIM_BATCH_SIZE = 100;
    public static final int MIN_RECONCILIATION_BATCH_SIZE = 1;
    public static final int MAX_ATTEMPTS = 5;
    public static final int MAX_ERROR_CHARACTERS = 1000;
    public static final int MAX_TABLE_NAME_CHARACTERS = 63;
    public static final Duration LEASE_TTL = Duration.ofMinutes(2);
    public static final Duration RETRY_DELAY = Duration.ofSeconds(10);
    public static final Duration SEND_TIMEOUT = Duration.ofSeconds(30);

    private EventOutboxPolicy() {}
}
