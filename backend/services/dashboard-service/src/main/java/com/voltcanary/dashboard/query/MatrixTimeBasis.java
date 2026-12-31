package com.voltcanary.dashboard.query;

/** What moment the values of a location matrix describe. */
enum MatrixTimeBasis {
    SNAPSHOT,
    MEASUREMENT_AGE_AT_ASOF,
    LATEST_STORED_RECORD_AT_ASOF,
    CURRENT_STATUS_AT_OWNER_READ,
    CURRENT_REGISTRATION_AND_STORED_RECORDS_AT_ASOF,
    UNSUPPORTED_DEPENDENCY,
}
