package com.voltcanary.aiagent.service;

/** Bounds for immutable dashboard review selection and restoration. */
final class DashboardReviewPolicy {

    static final int ACTION_COUNT = 1;
    static final int MAX_HISTORY_DEPTH = 30;
    static final int FIRST_RESTORE_STEP = 1;
    static final int RESTORE_PARAMETER_COUNT = 1;

    private DashboardReviewPolicy() {}
}
