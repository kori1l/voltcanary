package com.voltcanary.aiagent.service;

/** Answer of the dashboard service to a preparation request; it owns these states. */
enum DashboardPreparationStatus {
    READY,
    NEEDS_INPUT;

    boolean isStatus(Object value) {
        return name().equals(value);
    }
}
