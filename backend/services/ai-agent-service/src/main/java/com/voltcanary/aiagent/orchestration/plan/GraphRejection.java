package com.voltcanary.aiagent.orchestration.plan;

/** Reasons that canonical graph admission and the planner's exact correction feedback share. */
public enum GraphRejection {
    STEP_GOAL_MISSING,
    UNCOVERED_RETAINED_GOAL,
    PERFORMED_STEP_IMMUTABLE,
    PERFORMED_DEPENDENT_IMMUTABLE,
    DEPENDENCY_UNAVAILABLE,
    DEPENDENCY_CYCLE,
    UNKNOWN_FACT,
    UNKNOWN_OUTPUT_KEY,
    BINDING_TYPE_MISMATCH;

    IntentPlans.Rejected rejected() {
        return IntentPlans.reject(name());
    }
}
