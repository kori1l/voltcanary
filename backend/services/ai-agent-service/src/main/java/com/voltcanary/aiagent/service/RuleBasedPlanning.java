package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.i18n.AssistantLanguage;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.json.StableOrder;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Local fallback proposals; authorization and execution remain in their owning services. */
final class RuleBasedPlanning {

    private static final int SOURCE_ID_RANDOM_SUFFIX_LENGTH = 8;
    private static final int DEFAULT_ALERT_THRESHOLD_WATTS = 100;
    private static final int DEFAULT_ALERT_MIN_POINTS = 1;
    private static final int DEFAULT_ALERT_COOLDOWN_SECONDS = Math.toIntExact(
        Duration.ofMinutes(15).getSeconds()
    );
    private static final int DEFAULT_ALERT_DEDUPLICATION_SECONDS = Math.toIntExact(
        Duration.ofMinutes(15).getSeconds()
    );

    private RuleBasedPlanning() {}

    static AgentPlan plan(
        AuthenticatedUser user,
        String message,
        Map<String, Object> context,
        Clock clock
    ) {
        String normalized = message.toLowerCase(Locale.ROOT);
        var wishes = wishes(normalized, context);
        List<AgentAction> actions = new ArrayList<>();
        addReads(actions, wishes, context);
        addAlertRule(actions, wishes, context);
        addDevice(actions, wishes, message, context);
        addSimulationControl(actions, wishes, context);
        if (
            actions.isEmpty() &&
            wishes.contains(Wish.YAML_VALIDATION) &&
            !stringValue(context, "yamlConfig", "").isBlank()
        ) {
            actions.add(
                action(
                    AgentTool.VALIDATE_SIMULATOR_YAML,
                    "Validate simulator YAML",
                    "Validate provided simulator YAML without changing resources.",
                    false,
                    Map.of("yamlConfig", stringValue(context, "yamlConfig", ""))
                )
            );
        }

        return new AgentPlan(
            UUID.randomUUID(),
            user.userId(),
            message,
            actions.isEmpty()
                ? AssistantMessages.CLARIFICATION_REQUIRED.text()
                : "Planned " + actions.size() + " action(s)",
            actions.isEmpty()
                ? AssistantMessages.RULES_COULD_NOT_PREPARE_AN_ACTION_SELECT_AN_AI.text()
                : "I will use existing service APIs only, forward the user's token, and ask for confirmation before writes.",
            List.of(
                "No direct access to device, telemetry, or analytics tables.",
                "No accountId override. Ownership is enforced by downstream services from the user's token.",
                "No global admin token is used.",
                "Every plan and action execution is written to the ai-agent audit log."
            ),
            actions,
            clock.instant()
        );
    }

    /** What the words of the message ask for; one message can ask for several. */
    private enum Wish {
        DEMO_DEVICE,
        DEVICE,
        YAML_VALIDATION,
        SIMULATOR,
        RULE,
        RULE_TEST,
        ALERT_EXPLANATION,
        TELEMETRY,
        SIMULATION_START,
        SIMULATION_STOP,
    }

    private static Set<Wish> wishes(String normalized, Map<String, Object> context) {
        var wishes = EnumSet.noneOf(Wish.class);
        if (
            containsAny(normalized, "demo", "sample", "simulated") &&
            containsAny(normalized, "device", "plug", "fridge", "meter")
        ) {
            wishes.add(Wish.DEMO_DEVICE);
        }
        if (containsAny(normalized, "device", "sensor", "plug", "fridge", "meter")) {
            wishes.add(Wish.DEVICE);
        }
        if (
            containsAny(
                normalized,
                "validate",
                "check yaml",
                AssistantLanguage.PATTERN_VALIDATE_IMPERATIVE.value(),
                AssistantLanguage.PATTERN_VALIDATE_VERB.value()
            ) &&
            (normalized.contains("yaml") || contextValue(context, "yamlConfig") != null)
        ) {
            wishes.add(Wish.YAML_VALIDATION);
        }
        if (
            !wishes.contains(Wish.YAML_VALIDATION) &&
            containsAny(normalized, "simulator", "simulation", "yaml", "source", "telemetry source")
        ) {
            wishes.add(Wish.SIMULATOR);
        }
        if (
            containsAny(
                normalized,
                "alert rule",
                "rule",
                "threshold",
                "power spike",
                "configure alert"
            )
        ) {
            wishes.add(Wish.RULE);
        }
        if (containsAny(normalized, "test rule", "simulate rule", "preview rule")) {
            wishes.add(Wish.RULE_TEST);
        }
        if (
            containsAny(normalized, "explain alert", "why alert", "alert explanation") ||
            (contextValue(context, "alertId") != null && containsAny(normalized, "explain", "why"))
        ) {
            wishes.add(Wish.ALERT_EXPLANATION);
        }
        if (
            containsAny(normalized, "open telemetry", "telemetry window", "show telemetry") ||
            (contextValue(context, "deviceId") != null &&
                containsAny(normalized, "telemetry", "chart", "window"))
        ) {
            wishes.add(Wish.TELEMETRY);
        }
        if (containsAny(normalized, "start simulation", "start simulator")) {
            wishes.add(Wish.SIMULATION_START);
        }
        if (containsAny(normalized, "stop simulation", "stop simulator")) {
            wishes.add(Wish.SIMULATION_STOP);
        }
        return wishes;
    }

    private static void addReads(
        List<AgentAction> actions,
        Set<Wish> wishes,
        Map<String, Object> context
    ) {
        if (wishes.contains(Wish.ALERT_EXPLANATION)) {
            actions.add(
                action(
                    AgentTool.EXPLAIN_ALERT,
                    "Explain alert",
                    "Load alert details, related rule data when available, and the telemetry route for evidence.",
                    false,
                    Map.of("alertId", stringValue(context, "alertId", ""))
                )
            );
        }

        if (wishes.contains(Wish.TELEMETRY)) {
            actions.add(
                action(
                    AgentTool.OPEN_TELEMETRY_WINDOW,
                    "Open telemetry window",
                    "Open the device telemetry view with the current metric and time window.",
                    false,
                    telemetryParameters(context)
                )
            );
        }
    }

    private static void addAlertRule(
        List<AgentAction> actions,
        Set<Wish> wishes,
        Map<String, Object> context
    ) {
        if (wishes.contains(Wish.RULE_TEST)) {
            actions.add(
                action(
                    AgentTool.TEST_ALERT_RULE,
                    "Test alert rule",
                    "Preview an alert rule against the selected device and time window without saving it.",
                    false,
                    alertRuleParameters(context)
                )
            );
        } else if (wishes.contains(Wish.RULE)) {
            actions.add(
                action(
                    AgentTool.CREATE_ALERT_RULE,
                    "Create alert rule",
                    "Create a configurable alert rule using alert-service after confirmation.",
                    true,
                    alertRuleParameters(context)
                )
            );
        }
    }

    private static void addDevice(
        List<AgentAction> actions,
        Set<Wish> wishes,
        String message,
        Map<String, Object> context
    ) {
        if (wishes.contains(Wish.DEMO_DEVICE)) {
            actions.add(
                action(
                    AgentTool.CREATE_DEMO_DEVICE,
                    "Create demo device",
                    "Create a demo device with a simulator source and simulator configuration.",
                    true,
                    demoDeviceParameters(message, context)
                )
            );
        } else if (wishes.contains(Wish.DEVICE)) {
            actions.add(
                action(
                    AgentTool.CREATE_DEVICE,
                    "Create device",
                    "Create a device through device-service using the current user's authorization.",
                    true,
                    deviceParameters(message, context)
                )
            );
        }

        if (
            !wishes.contains(Wish.DEMO_DEVICE) &&
            (wishes.contains(Wish.SIMULATOR) || wishes.contains(Wish.DEVICE))
        ) {
            actions.add(
                action(
                    AgentTool.CREATE_DATA_SOURCE,
                    "Create simulator data source",
                    "Attach a SIMULATOR data source to the target device through device-service.",
                    true,
                    dataSourceParameters(message, context)
                )
            );
            actions.add(
                action(
                    AgentTool.CREATE_SIMULATOR_CONFIG,
                    "Create simulator config",
                    "Create or replace simulator YAML through simulator-service.",
                    true,
                    simulatorParameters(message, context)
                )
            );
        }
    }

    private static void addSimulationControl(
        List<AgentAction> actions,
        Set<Wish> wishes,
        Map<String, Object> context
    ) {
        if (wishes.contains(Wish.SIMULATION_START)) {
            actions.add(
                action(
                    AgentTool.START_SIMULATION,
                    "Start simulation",
                    "Start simulator telemetry for the target device.",
                    true,
                    Map.of("deviceId", stringValue(context, "deviceId", ""))
                )
            );
        }

        if (wishes.contains(Wish.SIMULATION_STOP)) {
            actions.add(
                action(
                    AgentTool.STOP_SIMULATION,
                    "Stop simulation",
                    "Stop simulator telemetry for the target device.",
                    true,
                    Map.of("deviceId", stringValue(context, "deviceId", ""))
                )
            );
        }
    }

    private static AgentAction action(
        AgentTool tool,
        String title,
        String description,
        boolean requiresConfirmation,
        Map<String, Object> parameters
    ) {
        return new AgentAction(
            UUID.randomUUID(),
            tool,
            title,
            description,
            requiresConfirmation,
            parameters
        );
    }

    private static Map<String, Object> deviceParameters(
        String message,
        Map<String, Object> context
    ) {
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("name", stringValue(context, "name", inferName(message)));
        parameters.put("type", stringValue(context, "type", inferType(message)));
        parameters.put("locationId", contextValue(context, "locationId"));
        parameters.put("manufacturer", stringValue(context, "manufacturer", "VoltCanary"));
        parameters.put("model", stringValue(context, "model", "AI-created"));
        return parameters;
    }

    private static Map<String, Object> dataSourceParameters(
        String message,
        Map<String, Object> context
    ) {
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("deviceId", contextValue(context, "deviceId"));
        parameters.put("sourceType", "SIMULATOR");
        parameters.put(
            "protocol",
            containsAny(message.toLowerCase(Locale.ROOT), "mqtt") ? "MQTT" : "REST"
        );
        parameters.put(
            "externalId",
            stringValue(
                context,
                "sourceId",
                "sim-" + UUID.randomUUID().toString().substring(0, SOURCE_ID_RANDOM_SUFFIX_LENGTH)
            )
        );
        return parameters;
    }

    private static Map<String, Object> simulatorParameters(
        String message,
        Map<String, Object> context
    ) {
        String sourceId = stringValue(
            context,
            "sourceId",
            "sim-" + UUID.randomUUID().toString().substring(0, SOURCE_ID_RANDOM_SUFFIX_LENGTH)
        );
        String profile = stringValue(context, "profile", inferProfile(message));
        String protocol = containsAny(message.toLowerCase(Locale.ROOT), "mqtt") ? "MQTT" : "HTTP";
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("deviceId", contextValue(context, "deviceId"));
        parameters.put("dataSourceId", contextValue(context, "dataSourceId"));
        parameters.put("name", stringValue(context, "simulatorName", sourceId + "-simulator"));
        parameters.put("profile", profile);
        parameters.put("protocol", protocol);
        parameters.put("sourceId", sourceId);
        parameters.put(
            "yamlConfig",
            stringValue(context, "yamlConfig", defaultYaml(sourceId, profile, protocol))
        );
        return parameters;
    }

    private static Map<String, Object> demoDeviceParameters(
        String message,
        Map<String, Object> context
    ) {
        Map<String, Object> parameters = StableOrder.copy(deviceParameters(message, context));
        String sourceId = stringValue(
            context,
            "sourceId",
            "sim-" + UUID.randomUUID().toString().substring(0, SOURCE_ID_RANDOM_SUFFIX_LENGTH)
        );
        parameters.put("profile", stringValue(context, "profile", inferProfile(message)));
        parameters.put("protocol", stringValue(context, "protocol", "HTTP"));
        parameters.put("sourceId", sourceId);
        parameters.put("preset", stringValue(context, "preset", "NORMAL_OPERATION"));
        parameters.put(
            "startImmediately",
            contextValue(context, "startImmediately") == null
                ? Boolean.FALSE
                : contextValue(context, "startImmediately")
        );
        return parameters;
    }

    private static Map<String, Object> alertRuleParameters(Map<String, Object> context) {
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("deviceId", contextValue(context, "deviceId"));
        parameters.put("from", contextValue(context, "from"));
        parameters.put("to", contextValue(context, "to"));
        parameters.put("name", stringValue(context, "ruleName", "AI suggested alert rule"));
        parameters.put(
            "description",
            stringValue(context, "description", "Created from assistant context.")
        );
        parameters.put("ruleType", stringValue(context, "ruleType", "THRESHOLD"));
        parameters.put("enabled", Boolean.TRUE);
        parameters.put("scopeType", contextValue(context, "deviceId") == null ? "FLEET" : "DEVICE");
        parameters.put("scopeId", contextValue(context, "deviceId"));
        parameters.put("metric", stringValue(context, "metric", "activePowerW"));
        parameters.put("conditionType", stringValue(context, "conditionType", "ABOVE_THRESHOLD"));
        parameters.put(
            "threshold",
            contextValue(context, "threshold") == null
                ? DEFAULT_ALERT_THRESHOLD_WATTS
                : contextValue(context, "threshold")
        );
        parameters.put("thresholdUnit", stringValue(context, "thresholdUnit", "W"));
        parameters.put("baselineMultiplier", contextValue(context, "baselineMultiplier"));
        parameters.put(
            "minPoints",
            contextValue(context, "minPoints") == null
                ? DEFAULT_ALERT_MIN_POINTS
                : contextValue(context, "minPoints")
        );
        parameters.put("severity", stringValue(context, "severity", "WARNING"));
        parameters.put(
            "cooldownSeconds",
            contextValue(context, "cooldownSeconds") == null
                ? DEFAULT_ALERT_COOLDOWN_SECONDS
                : contextValue(context, "cooldownSeconds")
        );
        parameters.put(
            "deduplicationWindowSeconds",
            contextValue(context, "deduplicationWindowSeconds") == null
                ? DEFAULT_ALERT_DEDUPLICATION_SECONDS
                : contextValue(context, "deduplicationWindowSeconds")
        );
        parameters.put("config", Map.of());
        return parameters;
    }

    private static Map<String, Object> telemetryParameters(Map<String, Object> context) {
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("deviceId", contextValue(context, "deviceId"));
        parameters.put("metric", stringValue(context, "metric", "activePowerW"));
        parameters.put("from", contextValue(context, "from"));
        parameters.put("to", contextValue(context, "to"));
        parameters.put("alertId", contextValue(context, "alertId"));
        return parameters;
    }

    private static String defaultYaml(String sourceId, String profile, String protocol) {
        return """
        schemaVersion: 1
        simulator:
          name: %s-simulator
          profile: %s
          mode: NORMAL
          protocol: %s
        target:
          sourceId: "%s"
        schedule:
          interval: 5s
          startDelay: 0s
          duration: 30m
          speed: 1.0
        metrics:
          voltageV:
            type: constant
            value: 230.0
          rssi:
            type: constant
            value: -61
          activePowerW:
            type: cycle
            offValue:
              mean: 1.4
            onValue:
              mean: 120.0
              noise: 8.0
            cycle:
              onDuration:
                min: 8m
                max: 16m
              offDuration:
                min: 20m
                max: 45m
          currentA:
            type: derived
            expression: "activePowerW / voltageV"
          energyWh:
            type: accumulator
            from: activePowerW
        relayState:
          type: derived
          expression: "activePowerW > 5 ? 'ON' : 'OFF'"
        anomalies: []
        """.formatted(sourceId, profile, protocol, sourceId);
    }

    private static String inferName(String message) {
        if (message.toLowerCase(Locale.ROOT).contains("fridge")) {
            return "AI Fridge";
        }
        return "AI Created Device";
    }

    private static String inferType(String message) {
        if (message.toLowerCase(Locale.ROOT).contains("fridge")) {
            return "FRIDGE";
        }
        return "SMART_PLUG";
    }

    private static String inferProfile(String message) {
        return inferType(message).equals("FRIDGE") ? "FRIDGE" : "GENERIC_APPLIANCE";
    }

    private static boolean containsAny(String value, String... tokens) {
        for (String token : tokens) {
            if (value.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private static String stringValue(Map<String, Object> context, String key, String fallback) {
        Object value = contextValue(context, key);
        return value == null || value.toString().isBlank() ? fallback : value.toString();
    }

    private static Object contextValue(Map<String, Object> context, String key) {
        return context == null ? null : context.get(key);
    }
}
