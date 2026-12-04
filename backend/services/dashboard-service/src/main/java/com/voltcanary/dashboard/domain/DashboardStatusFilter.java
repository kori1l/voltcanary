package com.voltcanary.dashboard.domain;

import java.util.Optional;

/** A catalog selection; ALL is never a persisted dashboard state. */
public enum DashboardStatusFilter {
    ACTIVE(DashboardStatus.ACTIVE),
    ARCHIVED(DashboardStatus.ARCHIVED),
    ALL(null);

    private final DashboardStatus status;

    DashboardStatusFilter(DashboardStatus status) {
        this.status = status;
    }

    public Optional<DashboardStatus> status() {
        return Optional.ofNullable(status);
    }
}
