package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.i18n.AssistantLanguage;
import com.voltcanary.aiagent.json.StableOrder;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Device choices are separate from dashboard review memory. */
final class DeviceTaskContext {

    private static final Pattern NAME = Pattern.compile(
        AssistantLanguage.PATTERN_DEVICE_NAMING_COMMAND.value()
    );
    private static final Pattern QUOTED = Pattern.compile(
        AssistantLanguage.PATTERN_QUOTED_DEVICE_NAME.value()
    );

    private DeviceTaskContext() {}

    static boolean requested(String message) {
        var request = Pattern.compile(
            AssistantLanguage.PATTERN_CREATE_RESOURCE_REQUEST.value()
        ).matcher(message);
        if (
            !request.find() ||
            request.group(2).matches(AssistantLanguage.PATTERN_NON_DEVICE_RESOURCE.value())
        ) {
            return false;
        }
        if (
            request.group(1).matches(AssistantLanguage.PATTERN_SIMULATION_REQUEST.value()) ||
            message.matches(AssistantLanguage.PATTERN_WITH_SIMULATOR.value())
        ) {
            return false;
        }
        // In 'create for this bus a dashboard', the bus is a referent, not the object being created.
        boolean referencedDevice = request
            .group(1)
            .matches(AssistantLanguage.PATTERN_FOR_RESOURCE.value());
        boolean dashboardFollows = message
            .substring(request.end())
            .matches(AssistantLanguage.PATTERN_DASHBOARD_PREFIX.value());
        return !(referencedDevice && dashboardFollows);
    }

    static Map<String, Object> prepare(String message, Map<String, Object> input) {
        var values = StableOrder.copy(input);
        if (!input.containsKey("originalDeviceRequest") && !requested(message)) {
            return values;
        }
        values.putIfAbsent("originalDeviceRequest", message);
        String latest = message;
        if (input.get("clarificationAnswers") instanceof List<?> answers && !answers.isEmpty()) {
            latest = String.valueOf(answers.getLast());
        }
        String name = explicitName(latest);
        if (
            name == null &&
            input.get("priorAssistantQuestion") instanceof String question &&
            ("name".equals(input.get("devicePendingField")) ||
                question.matches(AssistantLanguage.PATTERN_DEVICE_NAME_REPLY.value()))
        ) {
            String literal = unquote(latest);
            if (
                !literal.isBlank() &&
                literal.length() <= 255 &&
                !literal.contains("\n") &&
                !literal.matches(AssistantLanguage.PATTERN_BOOLEAN_REPLY.value())
            ) {
                name = literal;
            }
        }
        if (name != null) {
            values.put("name", name);
        }
        var field = Pattern.compile(
            AssistantLanguage.PATTERN_DEVICE_FIELD_ASSIGNMENT.value()
        ).matcher(latest);
        while (field.find()) {
            String word = field.group(1).toLowerCase(Locale.ROOT);
            values.put(fieldKey(word), unquote(field.group(2)));
        }
        if (
            input.get("priorAssistantQuestion") instanceof String question &&
            question.matches(AssistantLanguage.PATTERN_DEVICE_TYPE_QUESTION.value())
        ) {
            String literal = unquote(latest);
            if (!literal.isBlank() && literal.length() <= 100 && !literal.contains("\n")) {
                values.put("type", literal);
            }
        }
        return values;
    }

    static String explicitName(String message) {
        var named = NAME.matcher(message);
        String name = null;
        while (named.find()) {
            name = unquote(named.group(1));
        }
        if (name != null) {
            return name;
        }
        var quoted = QUOTED.matcher(message);
        return quoted.find() ? quoted.group(1).strip() : null;
    }

    private static String unquote(String value) {
        return value.strip().replaceAll("^[«\"']|[»\"']$", "").strip();
    }

    private static String fieldKey(String word) {
        if (word.matches(AssistantLanguage.PATTERN_DEVICE_TYPE_FIELD.value())) {
            return "type";
        }
        return word.matches(AssistantLanguage.PATTERN_DEVICE_MANUFACTURER_FIELD.value())
            ? "manufacturer"
            : "model";
    }
}
