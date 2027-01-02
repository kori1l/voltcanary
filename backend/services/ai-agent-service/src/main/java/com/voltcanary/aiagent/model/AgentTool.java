package com.voltcanary.aiagent.model;

import java.util.EnumSet;
import java.util.Set;

public enum AgentTool {
    CREATE_DEVICE,
    CREATE_NATIVE_TABLE,
    UPDATE_VEHICLE_MONITORING,
    APPLY_SOURCE_MAPPING,
    CREATE_DASHBOARD,
    UPDATE_DASHBOARD_DRAFT,
    CREATE_DATA_SOURCE,
    CREATE_SIMULATOR_CONFIG,
    VALIDATE_SIMULATOR_YAML,
    CREATE_ALERT_RULE,
    UPDATE_ALERT_RULE,
    TEST_ALERT_RULE,
    LIST_ALERT_RULES,
    LIST_ALERTS,
    EXPLAIN_ALERT,
    ACKNOWLEDGE_ALERT,
    RESOLVE_ALERT,
    OPEN_TELEMETRY_WINDOW,
    READ_LATEST_TELEMETRY,
    CHECK_CONNECTION,
    EXPLAIN_TELEMETRY_INTERVAL,
    CREATE_DEMO_DEVICE,
    START_SIMULATION,
    STOP_SIMULATION;

    private static final Set<AgentTool> CONVERSATION_READS = EnumSet.of(
        READ_LATEST_TELEMETRY,
        CHECK_CONNECTION,
        EXPLAIN_TELEMETRY_INTERVAL,
        LIST_ALERT_RULES,
        LIST_ALERTS,
        EXPLAIN_ALERT
    );

    /** Answers from stored evidence at once, because nothing changes that needs approval. */
    public boolean readsForConversation() {
        return CONVERSATION_READS.contains(this);
    }
}
