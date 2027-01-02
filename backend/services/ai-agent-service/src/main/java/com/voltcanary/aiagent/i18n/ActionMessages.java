package com.voltcanary.aiagent.i18n;

import com.voltcanary.common.web.LocalizedMessages;

/** Names of the actions on a review card; they share the bundle of the other assistant texts. */
public enum ActionMessages {
    ACTION_CREATE_DEVICE,
    ACTION_CREATE_DEMO_DEVICE,
    ACTION_CREATE_NATIVE_TABLE,
    ACTION_UPDATE_VEHICLE_MONITORING,
    ACTION_APPLY_SOURCE_MAPPING,
    ACTION_CREATE_DASHBOARD,
    ACTION_UPDATE_DASHBOARD_DRAFT,
    ACTION_CREATE_DATA_SOURCE,
    ACTION_CREATE_SIMULATOR_CONFIG,
    ACTION_VALIDATE_SIMULATOR_YAML,
    ACTION_START_SIMULATION,
    ACTION_STOP_SIMULATION,
    ACTION_CREATE_ALERT_RULE,
    ACTION_TEST_ALERT_RULE,
    ACTION_OPEN_TELEMETRY_WINDOW;

    public String text() {
        return LocalizedMessages.text("ai-agent-messages", name());
    }
}
