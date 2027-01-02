package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.i18n.ActionMessages;
import com.voltcanary.aiagent.i18n.AlertMessages;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.model.AgentTool;

/** What the reader sees as the name of an action, never its code. */
final class ActionTitles {

    private ActionTitles() {}

    static String of(AgentTool tool) {
        return switch (tool) {
            case READ_LATEST_TELEMETRY -> AssistantMessages.READ_LATEST_MEASUREMENT.text();
            case CHECK_CONNECTION -> AssistantMessages.CONNECTION_TITLE.text();
            case EXPLAIN_TELEMETRY_INTERVAL -> AssistantMessages.INTERVAL_REVIEW_TITLE.text();
            case LIST_ALERTS -> AlertMessages.ALERT_LIST_TITLE.text();
            case LIST_ALERT_RULES -> AlertMessages.ALERT_RULES_TITLE.text();
            case EXPLAIN_ALERT -> AlertMessages.ALERT_EXPLANATION_TITLE.text();
            case ACKNOWLEDGE_ALERT -> AlertMessages.ALERT_ACKNOWLEDGE_TITLE.text();
            case RESOLVE_ALERT -> AlertMessages.ALERT_RESOLVE_TITLE.text();
            case UPDATE_ALERT_RULE -> AlertMessages.ALERT_RULE_CHANGE_TITLE.text();
            case CREATE_DEVICE -> ActionMessages.ACTION_CREATE_DEVICE.text();
            case CREATE_DEMO_DEVICE -> ActionMessages.ACTION_CREATE_DEMO_DEVICE.text();
            case CREATE_NATIVE_TABLE -> ActionMessages.ACTION_CREATE_NATIVE_TABLE.text();
            case UPDATE_VEHICLE_MONITORING -> ActionMessages.ACTION_UPDATE_VEHICLE_MONITORING.text();
            case APPLY_SOURCE_MAPPING -> ActionMessages.ACTION_APPLY_SOURCE_MAPPING.text();
            case CREATE_DASHBOARD -> ActionMessages.ACTION_CREATE_DASHBOARD.text();
            case UPDATE_DASHBOARD_DRAFT -> ActionMessages.ACTION_UPDATE_DASHBOARD_DRAFT.text();
            case CREATE_DATA_SOURCE -> ActionMessages.ACTION_CREATE_DATA_SOURCE.text();
            case CREATE_SIMULATOR_CONFIG -> ActionMessages.ACTION_CREATE_SIMULATOR_CONFIG.text();
            case VALIDATE_SIMULATOR_YAML -> ActionMessages.ACTION_VALIDATE_SIMULATOR_YAML.text();
            case START_SIMULATION -> ActionMessages.ACTION_START_SIMULATION.text();
            case STOP_SIMULATION -> ActionMessages.ACTION_STOP_SIMULATION.text();
            case CREATE_ALERT_RULE -> ActionMessages.ACTION_CREATE_ALERT_RULE.text();
            case TEST_ALERT_RULE -> ActionMessages.ACTION_TEST_ALERT_RULE.text();
            case OPEN_TELEMETRY_WINDOW -> ActionMessages.ACTION_OPEN_TELEMETRY_WINDOW.text();
        };
    }
}
