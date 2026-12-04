package com.voltcanary.common.business.dashboard;

/** Shared resource-filter admission bounds; authorization decisions keep their own device budget. */
public final class DashboardScopePolicy {

    public static final int MAX_LOCATION_IDS = 500;
    public static final int MAX_DEVICE_TYPES = 50;
    public static final int MAX_LOCATION_TAGS = 50;
    public static final int MAX_METADATA_KEY_CHARACTERS = 100;

    private DashboardScopePolicy() {}
}
