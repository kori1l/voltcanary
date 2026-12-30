package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.model.ActionExecutionStatus;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import java.util.Set;

/** A reviewed list whose rows create independent devices, each with its own owner receipt. */
public final class DeviceGroup {

    static final int MINIMUM_ROWS = 2;
    private static final String SOURCE_FIELD = "source";
    private static final String CONNECTION_FIELD = "connection";
    private static final Set<ReviewedPlanStatus> RESUMABLE = Set.of(
        ReviewedPlanStatus.UNKNOWN,
        ReviewedPlanStatus.PARTIAL_SUCCESS,
        ReviewedPlanStatus.FAILED
    );

    private DeviceGroup() {}

    public static boolean matches(AgentPlan plan) {
        return (
            (plan.actions().size() >= MINIMUM_ROWS ||
                plan
                    .actions()
                    .stream()
                    .anyMatch(action -> action.parameters().containsKey(SOURCE_FIELD))) &&
            plan
                .actions()
                .stream()
                .allMatch(
                    action ->
                        action.tool() == AgentTool.CREATE_DEVICE &&
                        !action.parameters().containsKey(CONNECTION_FIELD)
                )
        );
    }

    public static boolean resumable(AgentPlan plan, ReviewedPlanStatus status) {
        return matches(plan) && RESUMABLE.contains(status);
    }

    /** The owner may already have committed a row whose response was never recorded. */
    static boolean uncertain(ActionExecutionStatus status) {
        return status == ActionExecutionStatus.UNKNOWN || status == ActionExecutionStatus.RUNNING;
    }
}
