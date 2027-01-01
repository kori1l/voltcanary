package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Exact metric admission shared by model preparation and confirmed navigation. */
public final class TelemetryWindowMetrics {

    private TelemetryWindowMetrics() {}

    public static List<Map<String, String>> choices(JsonNode catalogue) {
        if (catalogue == null || !catalogue.isArray()) {
            throw new IllegalArgumentException("TELEMETRY_METRIC_CATALOGUE_UNAVAILABLE");
        }
        var choices = new ArrayList<Map<String, String>>();
        for (var item : catalogue) {
            if (!item.path("name").isTextual() || item.path("name").asText().isBlank()) {
                throw new IllegalArgumentException("TELEMETRY_METRIC_CATALOGUE_UNAVAILABLE");
            }
            choices.add(
                Map.of(
                    "name",
                    item.path("name").asText(),
                    "unit",
                    item.path("unit").asText(""),
                    "displayName",
                    item.path("displayName").asText(item.path("name").asText())
                )
            );
        }
        return List.copyOf(choices);
    }

    public static void require(Object metric, Object choices) {
        if (metric == null) {
            return;
        }
        if (!(choices instanceof List<?> available)) {
            throw new IllegalArgumentException(
                "TELEMETRY_CONTEXT_REQUIRED: load workflow.context with the exact deviceIds before preparing a metric window"
            );
        }
        if (
            !(metric instanceof String name) ||
            available
                .stream()
                .noneMatch(
                    choice -> choice instanceof Map<?, ?> item && name.equals(item.get("name"))
                )
        ) {
            throw new IllegalArgumentException(
                "TELEMETRY_METRIC_UNAVAILABLE: use an exact name from telemetryMetricChoices, never an invented enum name or alias"
            );
        }
    }

    public static void requirePrepared(JsonNode payload, Map<String, Object> context) {
        if (!payload.has("metric")) {
            return;
        }
        if (!payload.path("deviceId").asText().equals(context.get("telemetryDeviceId"))) {
            throw new IllegalArgumentException(
                "TELEMETRY_CONTEXT_REQUIRED: load workflow.context with the command deviceId in deviceIds"
            );
        }
        require(
            payload.path("metric").isTextual()
                ? payload.path("metric").textValue()
                : payload.path("metric"),
            context.get("telemetryMetricChoices")
        );
    }

    public static void requireLatestPrepared(JsonNode payload, Map<String, Object> context) {
        if (
            !payload.path("deviceId").asText().equals(context.get("telemetryDeviceId")) ||
            !(context.get("telemetryMetricChoices") instanceof List<?> choices)
        ) {
            throw new IllegalArgumentException(
                "TELEMETRY_CONTEXT_REQUIRED: return outcome NEED_CONTEXT (omit command), requests=[{loaderId:'workflow.context',argumentsSchemaId:'workflow.context:args:1',arguments:{deviceIds:[<requested deviceId>]},cursor:null}]. Prepare only after telemetryDeviceId matches and telemetryMetricChoices are loaded."
            );
        }
        if (choices.isEmpty()) {
            if (payload.hasNonNull("metric")) {
                throw new IllegalArgumentException(
                    "TELEMETRY_NO_DATA: omit metric to report NO_DATA; never invent a metric"
                );
            }
            return;
        }
        if (!payload.hasNonNull("metric")) {
            throw new IllegalArgumentException(
                "TELEMETRY_METRIC_REQUIRED: select the requested exact telemetryMetricChoices name or ask which metric"
            );
        }
        requirePrepared(payload, context);
    }
}
