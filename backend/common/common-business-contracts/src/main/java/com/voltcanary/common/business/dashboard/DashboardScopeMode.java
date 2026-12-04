package com.voltcanary.common.business.dashboard;

/** Current resource-selection modes shared by dashboard composition and the device owner. */
public enum DashboardScopeMode {
    ALL,
    DYNAMIC,
    FIXED,
    UNBOUND;

    public static DashboardScopeMode fromWire(String value) {
        return valueOf(value);
    }
}
