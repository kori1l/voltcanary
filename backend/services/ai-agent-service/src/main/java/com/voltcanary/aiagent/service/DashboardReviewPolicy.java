package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.port.PlanStore;
import java.util.List;

/** Bounds for immutable dashboard review selection and restoration. */
final class DashboardReviewPolicy {

    static final int ACTION_COUNT = 1;
    static final int MAX_HISTORY_DEPTH = 30;
    static final int FIRST_RESTORE_STEP = 1;
    static final int RESTORE_PARAMETER_COUNT = 1;

    private DashboardReviewPolicy() {}

    static boolean dashboardReview(PlanStore.Stored review) {
        return (
            review != null &&
            review.plan().actions().size() == ACTION_COUNT &&
            List.of(AgentTool.CREATE_DASHBOARD, AgentTool.UPDATE_DASHBOARD_DRAFT).contains(
                review.plan().actions().getFirst().tool()
            )
        );
    }
}
