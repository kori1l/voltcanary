package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import lombok.RequiredArgsConstructor;

/** The part of the owner's widget catalogue that the model needs to choose and set a widget. */
@RequiredArgsConstructor
final class WidgetTypeDescriptions {

    private static final int INITIAL_WIDGET_TYPE_VERSION = 1;

    private final ObjectMapper mapper;

    Map<String, Object> describe(JsonNode widget) {
        Map<String, Object> description = new LinkedHashMap<>();
        description.put("type", widget.path("type").asText());
        description.put("title", widget.path("title").asText());
        description.put("description", widget.path("description").asText());
        description.put(
            "typeVersion",
            widget.path("typeVersion").asInt(INITIAL_WIDGET_TYPE_VERSION)
        );
        for (String field : List.of(
            "units",
            "timeBasis",
            "maxSeries",
            "maxRows",
            "maxDetailDevices",
            "sizeConstraints"
        )) {
            if (widget.has(field)) description.put(
                field,
                mapper.convertValue(widget.path(field), Object.class)
            );
        }
        description.put(
            "visualizations",
            StreamSupport.stream(widget.path("visualizations").spliterator(), false)
                .map(JsonNode::asText)
                .toList()
        );
        description.put(
            "reducers",
            StreamSupport.stream(widget.path("reducers").spliterator(), false)
                .map(JsonNode::asText)
                .toList()
        );
        if (widget.path("capabilities").isObject()) description.put(
            "capabilities",
            capabilityHint(widget.path("capabilities"))
        );
        return description;
    }

    private Map<String, Object> capabilityHint(JsonNode descriptor) {
        var result = new LinkedHashMap<String, Object>();
        result.put("version", descriptor.path("version").asInt());
        result.put("dataKind", descriptor.path("dataKind").asText());
        result.put(
            "valueTypes",
            StreamSupport.stream(descriptor.path("valueTypes").spliterator(), false)
                .map(JsonNode::asText)
                .toList()
        );
        var viewTypes = new LinkedHashMap<String, List<String>>();
        descriptor
            .path("visualizationValueTypes")
            .fields()
            .forEachRemaining(entry ->
                viewTypes.put(
                    entry.getKey(),
                    StreamSupport.stream(entry.getValue().spliterator(), false)
                        .map(JsonNode::asText)
                        .toList()
                )
            );
        result.put("visualizationValueTypes", viewTypes);
        result.put(
            "binding",
            Map.of(
                "modes",
                StreamSupport.stream(descriptor.path("binding").path("modes").spliterator(), false)
                    .map(JsonNode::asText)
                    .toList(),
                "maxDevices",
                descriptor.path("binding").path("maxDevices").asInt(),
                "sourceRequired",
                descriptor.path("binding").path("sourceRequired").asBoolean(),
                "metricRequired",
                descriptor.path("binding").path("metricRequired").asBoolean()
            )
        );
        var settings = new LinkedHashMap<String, String>();
        for (JsonNode setting : descriptor.path("settings")) {
            String choices = StreamSupport.stream(setting.path("choices").spliterator(), false)
                .map(choice -> choice.path("value").asText())
                .collect(Collectors.joining("|"));
            settings.put(
                setting.path("key").asText(),
                setting.path("type").asText() +
                    "; default=" +
                    setting.path("defaultValue").asText("automatic") +
                    (choices.isEmpty() ? "" : "; choices=" + choices)
            );
        }
        result.put("settings", settings);
        // Keep descriptive and typed owner contracts alongside the compact legacy hint.
        result.put(
            "settingContracts",
            mapper.convertValue(modelSettingContracts(descriptor.path("settings")), List.class)
        );
        if (descriptor.path("settingsSchema").isObject()) {
            result.put(
                "settingsSchema",
                mapper.convertValue(descriptor.path("settingsSchema"), Map.class)
            );
        }
        return result;
    }

    private static JsonNode modelSettingContracts(JsonNode settings) {
        JsonNode contracts = settings.deepCopy();
        for (JsonNode setting : contracts) {
            if (setting instanceof ObjectNode value) {
                value.remove(List.of("labelKey", "groupKey"));
                for (JsonNode choice : value.path("choices")) {
                    if (choice instanceof ObjectNode option) {
                        option.remove("labelKey");
                    }
                }
            }
        }
        return contracts;
    }
}
