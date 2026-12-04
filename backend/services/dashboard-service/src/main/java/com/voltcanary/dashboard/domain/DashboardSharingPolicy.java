package com.voltcanary.dashboard.domain;

/** Independent sharing admission, candidate discovery and audit read budgets. */
public final class DashboardSharingPolicy {

    public static final int MAX_AUDIENCE_RECIPIENTS = 100;
    public static final int MAX_PREVIEW_RECIPIENTS = 50;
    public static final int MAX_TEAM_CANDIDATES = 100;
    public static final int MAX_AUDIT_ROWS = 100;
    public static final int REVISION_INCREMENT = 1;

    private DashboardSharingPolicy() {}
}
