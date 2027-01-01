package com.voltcanary.dashboard.domain;

/** Actions in the lifecycle audit of a dashboard. */
public enum DashboardLifecycleAction {
    CREATED,
    COPIED,
    DRAFT_SAVED,
    ROLLBACK_DRAFT,
    PUBLISHED,
    ARCHIVED,
    RESTORED,
    DELETED,
}
