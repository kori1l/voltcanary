package com.voltcanary.dashboard.query;

/** How the parts of one panel relate in time. */
enum EvidenceConsistency {
    OWNER_READ_SNAPSHOTS_SHARED_QUERY_ASOF,
    NATIVE_TABLE_LIVE,
    STORED_RULE_MEASURE,
}
