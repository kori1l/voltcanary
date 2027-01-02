package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.port.PrimaryTelemetryReads;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Actions that only read telemetry of one device. */
@RequiredArgsConstructor
public final class TelemetryTools {

    private final PrimaryTelemetryReads telemetry;
    private final LatestTelemetryRead latest;
    private final ConnectionCheck connections;
    private final IntervalExplanation intervals;

    /** The chart may open only for a metric that the device has really recorded. */
    Map<String, Object> openWindow(AgentAction action, String authorization) {
        UUID device = device(action);
        var choices = TelemetryWindowMetrics.choices(telemetry.metrics(device, authorization));
        TelemetryWindowMetrics.require(action.parameters().get("metric"), choices);
        return Map.of("route", TelemetryRoute.of(device, action.parameters()));
    }

    Map<String, Object> latest(AgentAction action, String authorization) {
        return latest.read(action.parameters(), authorization);
    }

    Map<String, Object> checkConnection(AgentAction action, String authorization) {
        return connections.read(device(action), authorization);
    }

    Map<String, Object> explainInterval(AgentAction action, String authorization) {
        return intervals.read(action.parameters(), authorization);
    }

    private static UUID device(AgentAction action) {
        return UUID.fromString(String.valueOf(action.parameters().get("deviceId")));
    }
}
