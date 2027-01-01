package com.voltcanary.analytics.domain;

/** State of an anomaly or a recommendation. The next calculation of the device replaces it. */
public enum FindingStatus {
    ACTIVE,
    SUPERSEDED,
}
