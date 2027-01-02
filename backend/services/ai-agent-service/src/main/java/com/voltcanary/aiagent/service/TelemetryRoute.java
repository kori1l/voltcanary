package com.voltcanary.aiagent.service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Console address of the readings of one device, optionally for a metric, a period and an alert. */
final class TelemetryRoute {

    private TelemetryRoute() {}

    static String of(Object deviceId, Map<String, Object> parameters) {
        var route = new StringBuilder("/devices/")
            .append(encode(deviceId))
            .append("?tab=telemetry");
        appendQuery(route, "metric", parameters.get("metric"));
        appendQuery(route, "from", parameters.get("from"));
        appendQuery(route, "to", parameters.get("to"));
        appendQuery(route, "alertId", parameters.get("alertId"));
        return route.toString();
    }

    private static void appendQuery(StringBuilder route, String key, Object value) {
        if (value != null && !value.toString().isBlank()) {
            route.append('&').append(key).append('=').append(encode(value));
        }
    }

    private static String encode(Object value) {
        return URLEncoder.encode(value.toString(), StandardCharsets.UTF_8);
    }
}
