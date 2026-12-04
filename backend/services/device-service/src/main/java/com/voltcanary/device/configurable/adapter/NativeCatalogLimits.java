package com.voltcanary.device.configurable.adapter;

import java.time.Duration;

/** Owner catalog admission, discovery and provisioning policies. */
final class NativeCatalogLimits {

    static final int SCHEMA_CACHE_ENTRIES = 256;
    static final int MAX_ACCOUNT_DATASETS = 100;
    static final int MIN_LIST_ROWS = 1;
    static final int MAX_LIST_ROWS = 100;
    static final int MAX_ARCHIVED_LIST_ROWS = 100;
    static final long INITIAL_SCHEMA_REVISION = 1L;
    static final long INITIAL_DATA_VERSION = 1L;
    static final Duration LOCK_TIMEOUT = Duration.ofSeconds(2);
    static final Duration STATEMENT_TIMEOUT = Duration.ofSeconds(10);

    private NativeCatalogLimits() {}
}
