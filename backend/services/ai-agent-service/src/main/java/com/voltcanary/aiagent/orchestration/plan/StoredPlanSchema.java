package com.voltcanary.aiagent.orchestration.plan;

import java.util.Arrays;

/** Stored orchestration schema versions, not the plan's optimistic revision. */
public enum StoredPlanSchema {
    STATE_ONLY(1),
    GRAPH_EXECUTION(2);

    private final int version;

    StoredPlanSchema(int version) {
        this.version = version;
    }

    public int version() {
        return version;
    }

    public static StoredPlanSchema fromVersion(int value) {
        return Arrays.stream(values())
            .filter(schema -> schema.version == value)
            .findFirst()
            .orElseThrow(() -> IntentPlans.reject("UNSUPPORTED_PERSISTED_PLAN_SCHEMA"));
    }
}
