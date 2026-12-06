package com.voltcanary.aiagent.adapter;

/** Dashboard capability purposes admitted by the scoped loader request schema. */
public enum ScopedDashboardPurpose {
    CURRENT,
    HISTORY,
    MAP,
    DOMAIN;

    public String wireValue() {
        return name();
    }
}
