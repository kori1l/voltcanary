package com.voltcanary.aiagent.adapter;

import com.fasterxml.jackson.databind.JsonNode;

/** Instructions that depend on this dashboard request rather than on the skill itself. */
final class DashboardStepGuidance {

    static final String OWN_PART =
        "The user's message can hold more than this dashboard step. Alert rules, notifications and device setup are " +
        "prepared by their own steps. Prepare the dashboard part; do not decline, ask or comment because of the other parts.";
    static final String DEVICE_WITHOUT_READINGS =
        "A dashboardDevices entry with hasMetrics=false is an authorized device that has not sent its first reading. " +
        "Adding it to a common chart is supported: emit one show_history with dataRef from a device that has the metric, " +
        "put the ref of the device without readings in otherDeviceRefs, and return PREPARED. " +
        "State in the explanation that this device has not sent readings yet.";

    private DashboardStepGuidance() {}

    static String forContext(JsonNode workflowContext) {
        boolean withReadings = false;
        boolean withoutReadings = false;
        for (var device : workflowContext.path("dashboardDevices")) {
            var hasMetrics = device.path("hasMetrics");
            if (!hasMetrics.isBoolean()) {
                continue;
            }
            if (hasMetrics.booleanValue()) {
                withReadings = true;
            } else {
                withoutReadings = true;
            }
        }
        return withReadings && withoutReadings
            ? OWN_PART + "\n" + DEVICE_WITHOUT_READINGS
            : OWN_PART;
    }
}
