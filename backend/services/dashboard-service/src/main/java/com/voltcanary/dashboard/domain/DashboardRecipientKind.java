package com.voltcanary.dashboard.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum DashboardRecipientKind {
    USER,
    TEAM;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static DashboardRecipientKind fromWire(String value) {
        return valueOf(value);
    }
}
