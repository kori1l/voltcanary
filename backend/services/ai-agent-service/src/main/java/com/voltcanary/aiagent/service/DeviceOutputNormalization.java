package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.json.StableOrder;
import com.voltcanary.aiagent.llm.LlmActionDraft;
import com.voltcanary.aiagent.llm.LlmPlanDraft;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.port.TraceStatus;
import com.voltcanary.aiagent.trace.AssistantTrace;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One deterministic pass. Unknown fields and conflicting values remain rejected by the sanitizer. */
final class DeviceOutputNormalization {

    private static final Map<String, String> ALIASES = Map.of(
        "deviceName",
        "name",
        "deviceType",
        "type"
    );

    private DeviceOutputNormalization() {}

    static LlmPlanDraft normalize(LlmPlanDraft draft, Map<String, Object> context) {
        if (draft.actions() == null) {
            return draft;
        }
        var actions = draft
            .actions()
            .stream()
            .map(action -> normalize(action, context))
            .toList();
        return new LlmPlanDraft(
            draft.provider(),
            draft.model(),
            draft.summary(),
            draft.explanation(),
            actions,
            draft.clarification()
        );
    }

    private static LlmActionDraft normalize(LlmActionDraft action, Map<String, Object> context) {
        if (
            !AgentTool.CREATE_DEVICE.name().equalsIgnoreCase(action.tool()) ||
            action.parameters() == null
        ) {
            return action;
        }
        var parameters = new LinkedHashMap<>(action.parameters());
        var changed = new ArrayList<String>();
        renameAliases(parameters, changed);
        resolveType(parameters, context, changed);
        dropRepeatedConnection(parameters, context, changed);
        if (changed.isEmpty()) {
            return action;
        }
        AssistantTrace.event(
            "DEVICE_NORMALIZATION",
            TraceStatus.SUCCEEDED,
            "EQUIVALENT_FIELDS",
            Map.of("rules", changed)
        );
        return new LlmActionDraft(
            action.tool(),
            action.title(),
            action.description(),
            Collections.unmodifiableMap(parameters)
        );
    }

    private static void renameAliases(Map<String, Object> parameters, List<String> changed) {
        for (var alias : StableOrder.of(ALIASES).entrySet()) {
            Object value = parameters.get(alias.getKey());
            if (
                value instanceof String &&
                (!parameters.containsKey(alias.getValue()) ||
                    value.equals(parameters.get(alias.getValue())))
            ) {
                parameters.put(alias.getValue(), value);
                parameters.remove(alias.getKey());
                changed.add(alias.getKey() + " -> " + alias.getValue());
            }
        }
    }

    private static void resolveType(
        Map<String, Object> parameters,
        Map<String, Object> context,
        List<String> changed
    ) {
        if (
            parameters.get("typeRef") instanceof String supplied &&
            context.get("deviceTypes") instanceof List<?> types
        ) {
            var matches = types
                .stream()
                .filter(Map.class::isInstance)
                .map(value -> (Map<?, ?>) value)
                .filter(
                    value -> supplied.equals(value.get("ref")) || supplied.equals(value.get("code"))
                )
                .toList();
            if (matches.size() == 1) {
                String target = supplied.equals(matches.getFirst().get("ref"))
                    ? "deviceTypeRef"
                    : "type";
                if (!parameters.containsKey(target) || supplied.equals(parameters.get(target))) {
                    parameters.put(target, supplied);
                    parameters.remove("typeRef");
                    changed.add("typeRef -> " + target + " (current catalogue)");
                }
            }
        }
    }

    /** Only a redundant hint is dropped; network configuration is never accepted from the model. */
    private static void dropRepeatedConnection(
        Map<String, Object> parameters,
        Map<String, Object> context,
        List<String> changed
    ) {
        if (
            context.containsKey("deviceSetupCapabilities") &&
            context.get("originalDeviceRequest") instanceof String original
        ) {
            try {
                var expected = DeviceConnectionIntent.hsl(original);
                if (!expected.isEmpty() && expected.equals(parameters.get("connection"))) {
                    parameters.remove("connection");
                    changed.add("connection -> server-owned intent");
                }
            } catch (IllegalArgumentException invalid) {
                // The compiler will ask for the genuinely ambiguous transport identity.
            }
        }
    }
}
