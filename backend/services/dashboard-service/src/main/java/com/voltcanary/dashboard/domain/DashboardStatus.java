package com.voltcanary.dashboard.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum DashboardStatus {
    ACTIVE,
    ARCHIVED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static DashboardStatus fromWire(String value) {
        return valueOf(value);
    }
}
