package com.voltcanary.common.business.dashboard;

/** How measurement age should be interpreted, independently of registration state. */
public enum DashboardFreshnessPolicy {
    PERIODIC,
    SPARSE,
    MANUAL,
}
