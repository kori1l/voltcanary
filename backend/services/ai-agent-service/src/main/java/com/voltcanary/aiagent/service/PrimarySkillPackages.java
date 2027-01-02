package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.adapter.PrivateKnowledgeSearchLoader;
import com.voltcanary.aiagent.adapter.ScopedDomainContextLoaders;
import com.voltcanary.aiagent.devicegroup.DeviceGroupSkill;
import com.voltcanary.aiagent.domain.DashboardCompositionLimits;
import com.voltcanary.aiagent.domain.DashboardOperationValues;
import com.voltcanary.aiagent.i18n.AssistantLanguage;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.nativeops.NativeMappingSkill;
import com.voltcanary.aiagent.nativeops.NativeSourceCaptureLoader;
import com.voltcanary.aiagent.nativeops.NativeTableSkill;
import com.voltcanary.aiagent.orchestration.context.ContextLoaderIds;
import com.voltcanary.aiagent.orchestration.context.HistoryPagePolicy;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.ParameterProposalPolicy;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.SkillConfirmation;
import com.voltcanary.aiagent.orchestration.contract.SkillExecutionMode;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.vehicle.VehicleMonitoringSkill;
import com.voltcanary.common.events.alert.AlertRuleConditionType;
import com.voltcanary.common.events.alert.AlertRuleType;
import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.events.analytics.ThresholdWindowEvent;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Deployment-owned tool contracts. Only the model interprets names, periods, types and replies. */
public final class PrimarySkillPackages {

    private static final String INITIAL_VERSION = "1";
    private static final Set<String> ARRAY_FIELDS = Set.of(
        "deviceIds",
        "widgetKeys",
        "possibleCauses",
        AlertRuleReview.CHANNEL_IDS
    );
    private static final Set<String> NUMBER_FIELDS = Set.of(
        "threshold",
        "windowSeconds",
        ThresholdWindowEvent.OPENING_DELAY_SECONDS
    );
    private static final Set<String> BOOLEAN_FIELDS = Set.of(
        "enabled",
        "startImmediately",
        ThresholdWindowEvent.AUTO_RECOVERY,
        AlertRuleReview.ALL_CHANNELS
    );

    private final ObjectMapper mapper;
    private final ProtocolValidator validator;
    private final List<ScopedDomainContextLoaders.Definition> domain;

    private PrimarySkillPackages(
        ObjectMapper mapper,
        ProtocolValidator validator,
        List<ScopedDomainContextLoaders.Definition> domain
    ) {
        this.mapper = mapper;
        this.validator = validator;
        this.domain = domain;
    }

    public static List<SkillRegistry.Package> build(
        ObjectMapper mapper,
        ProtocolValidator validator,
        List<ScopedDomainContextLoaders.Definition> domain
    ) {
        var skills = new PrimarySkillPackages(mapper, validator, domain);
        var packages = new ArrayList<SkillRegistry.Package>();
        for (var tool : AgentTool.values()) {
            packages.add(skills.forTool(tool));
        }
        packages.add(skills.declared(DashboardSkillContract.REFINE, AgentTool.CREATE_DASHBOARD));
        packages.add(DeviceGroupSkill.create(mapper, validator));
        return packages;
    }

    private SkillRegistry.Package forTool(AgentTool tool) {
        return switch (tool) {
            case UPDATE_VEHICLE_MONITORING -> VehicleMonitoringSkill.create(mapper, validator);
            case APPLY_SOURCE_MAPPING -> NativeMappingSkill.create(mapper, validator);
            case CREATE_NATIVE_TABLE -> NativeTableSkill.create(mapper, validator);
            default -> declared(tool.name(), tool);
        };
    }

    private SkillRegistry.Package declared(String id, AgentTool tool) {
        boolean dashboard = DashboardSkillContract.supports(id);
        String version = dashboard ? DashboardSkillContract.VERSION : INITIAL_VERSION;
        var fields = fields(tool);
        if (id.equals(DashboardSkillContract.UPDATE)) {
            fields.put(ExplicitDashboardLookup.TARGET_FIELD, ExplicitDashboardLookup.TARGET_TYPE);
        }
        if (dashboard && !id.equals(DashboardSkillContract.CREATE)) {
            fields.put("widgetKeys", "array");
        }
        var input = mapper
            .createObjectNode()
            .put("type", "object")
            .put("additionalProperties", false);
        var properties = input.putObject("properties");
        var rules = new ArrayList<AssistantProtocol.ManifestParameterRulesItem>();
        fields.forEach((field, type) -> {
            describeParameter(properties.putObject(field), tool, field, type);
            rules.add(rule(tool, field, type));
        });
        JsonNode command = dashboard
            ? DashboardSkillContract.schema(mapper, id)
            : command(tool, input);
        String instructions = dashboard
            ? DashboardSkillGuide.render(mapper, id)
            : instructions(id, tool, version);
        var loaderSchemas = new LinkedHashMap<String, String>();
        var schemas = new LinkedHashMap<String, JsonNode>();
        schemas.put(id + ":input:" + version, input);
        schemas.put(id + ":command:" + version, command);
        schemas.put(id + ":output:" + version, output(id, version, command));
        addLoaders(tool, dashboard, loaderSchemas, schemas);
        var manifest = new AssistantProtocol.Manifest(
            AssistantProtocol.VERSION,
            "skill.manifest",
            id.toLowerCase(Locale.ROOT),
            version,
            id,
            workflowDescription(id, tool, command),
            List.of(AssistantProtocol.VERSION),
            id + ":input:" + version,
            id + ":output:" + version,
            id + ":command:" + version,
            rules,
            outputs(tool),
            SkillExecutionMode.MODEL,
            SkillConfirmation.REVIEW_REQUIRED,
            loaderSchemas.keySet().stream().sorted().toList(),
            List.of(id),
            List.of("SCOPED_DOMAIN_PREPARATION", "IMMUTABLE_REVIEW"),
            "primary",
            PrimarySkillLimits.MAX_CONTEXT_BYTES,
            new AssistantProtocol.ManifestInstructions(
                instructions,
                SkillRegistry.digest(instructions)
            )
        );
        return new SkillRegistry.Package(
            mapper.valueToTree(manifest),
            schemas,
            Set.of(),
            loaderSchemas,
            fields
                .entrySet()
                .stream()
                .filter(
                    field -> field.getValue().endsWith("-id") || field.getKey().equals("deviceIds")
                )
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet())
        );
    }

    private static void describeParameter(
        ObjectNode schema,
        AgentTool tool,
        String field,
        String type
    ) {
        schema.put("type", type.endsWith("-id") ? "string" : type);
        if (field.endsWith("Id")) {
            schema.put("format", "uuid");
        }
        if (type.equals("array")) {
            schema.putObject("items").put("type", "string");
        }
        if (field.equals("period")) {
            var values = schema.putArray("enum");
            for (var period : DashboardOperationValues.Period.values()) {
                values.add(period.wireValue());
            }
        }
        if (field.equals("name")) {
            schema.put(
                "maxLength",
                tool == AgentTool.CREATE_DASHBOARD || tool == AgentTool.UPDATE_DASHBOARD_DRAFT
                    ? DashboardCompositionLimits.MAX_NAME_CHARACTERS
                    : PrimarySkillLimits.MAX_GENERAL_NAME_CHARACTERS
            );
        }
        if (
            tool == AgentTool.CREATE_DEVICE &&
            (field.equals("manufacturer") || field.equals("model"))
        ) {
            schema.put("maxLength", PrimarySkillLimits.MAX_DEVICE_DETAILS_CHARACTERS);
        }
        if (field.equals(ThresholdWindowEvent.OPENING_DELAY_SECONDS)) {
            schema.put("minimum", 0).put("maximum", ThresholdWindowEvent.MAX_OPENING_DELAY_SECONDS);
        }
        if (field.equals("ruleType")) {
            var values = schema.putArray("enum");
            for (var ruleType : AlertRuleType.values()) {
                values.add(ruleType.name());
            }
        }
        if (field.equals("conditionType")) {
            var values = schema.putArray("enum");
            var supported =
                tool == AgentTool.UPDATE_ALERT_RULE
                    ? AlertRuleReview.LIMITS
                    : EnumSet.allOf(AlertRuleConditionType.class);
            for (var conditionType : supported) {
                values.add(conditionType.name());
            }
        }
        if (field.equals("severity")) {
            var values = schema.putArray("enum");
            for (var severity : AlertSeverity.values()) {
                values.add(severity.name());
            }
        }
        if (tool == AgentTool.LIST_ALERTS && field.equals("status")) {
            var values = schema.putArray("enum");
            for (var selection : AlertSelection.values()) {
                values.add(selection.name());
            }
        }
    }

    private static AssistantProtocol.ManifestParameterRulesItem rule(
        AgentTool tool,
        String field,
        String type
    ) {
        boolean mandatory = required(tool).contains(field);
        ParameterProposalPolicy policy =
            tool == AgentTool.CREATE_DEVICE && field.equals("type")
                ? ParameterProposalPolicy.USER_ONLY
                : ParameterProposalPolicy.MODEL_MAY_PROPOSE;
        return new AssistantProtocol.ManifestParameterRulesItem(
            field,
            type,
            mandatory,
            false,
            field,
            type.equals("string") ? PrimarySkillLimits.MAX_STRING_PARAMETER_CHARACTERS : null,
            List.of(),
            policy
        );
    }

    private static JsonNode command(AgentTool tool, ObjectNode input) {
        var command = input.deepCopy();
        var required = command.putArray("required");
        required(tool).forEach(required::add);
        if (tool == AgentTool.CREATE_DEVICE || tool == AgentTool.CREATE_DATA_SOURCE) {
            var commandFields = command.path("properties");
            String modeField =
                tool == AgentTool.CREATE_DEVICE
                    ? HslReviewTarget.CREATE_MODE_FIELD
                    : HslReviewTarget.SOURCE_MODE_FIELD;
            String keyField =
                tool == AgentTool.CREATE_DEVICE
                    ? HslReviewTarget.CREATE_KEY_FIELD
                    : HslReviewTarget.SOURCE_KEY_FIELD;
            var modes = ((ObjectNode) commandFields.path(modeField)).putArray("enum");
            for (var mode : HslReviewTarget.Mode.values()) {
                modes.add(mode.wireValue());
            }
            ((ObjectNode) commandFields.path(keyField)).put(
                "pattern",
                HslReviewTarget.VEHICLE_KEY_PATTERN
            );
        }
        if (tool == AgentTool.CREATE_DATA_SOURCE) {
            ((ObjectNode) command.path("properties").path("provider"))
                .putArray("enum")
                .add(HslReviewTarget.PROVIDER);
        }
        return command;
    }

    private static List<AssistantProtocol.ManifestOutputsItem> outputs(AgentTool tool) {
        return switch (tool) {
            case CREATE_DEVICE, CREATE_DEMO_DEVICE -> List.of(
                new AssistantProtocol.ManifestOutputsItem("deviceId", "device-id")
            );
            case CREATE_DASHBOARD, UPDATE_DASHBOARD_DRAFT -> List.of(
                new AssistantProtocol.ManifestOutputsItem("dashboardId", "dashboard-id")
            );
            case CREATE_DATA_SOURCE -> List.of(
                new AssistantProtocol.ManifestOutputsItem("dataSourceId", "source-id")
            );
            case CREATE_ALERT_RULE -> List.of(
                new AssistantProtocol.ManifestOutputsItem("ruleId", "rule-id")
            );
            default -> List.of();
        };
    }

    private static String instructions(String id, AgentTool tool, String version) {
        return PrimarySkillGuide.render(
            tool,
            description(tool),
            "Prepare " +
                id +
                " only through command schema " +
                id +
                ":command:" +
                version +
                ". " +
                "command.schemaVersion='" +
                version +
                "'. Only registered parameters, no execution claims. " +
                "Use the exact current message, mandatory history/question/options and confirmed facts. " +
                "Optional fields remain optional; propose a suitable name rather than asking for optional metadata. " +
                (tool == AgentTool.CREATE_DEVICE
                    ? "For an explicitly selected location, set locationId to its exact ref from the current locations catalogue. " +
                      AssistantLanguage.PROMPT_VEHICLE_TYPE_EXAMPLE.value() +
                      " " +
                      "When the user identifies a real HSL bus or tram by its exact vehicle key, put that key in hslVehicleKey " +
                      "and the transport mode in hslMode (bus or tram), even if a later step connects the feed. " +
                      "These fields are used to check whether the device already exists before confirmation. " +
                      "For example, a request to add HSL bus 0012-02512 uses hslMode=bus and hslVehicleKey=0012-02512. " +
                      "The vehicle key does not belong in manufacturer or model. Omit the two HSL fields for ordinary devices. "
                    : "") +
                (tool == AgentTool.CREATE_DATA_SOURCE
                    ? "If contract.resolvedInputs contains deviceId, copy that exact deviceId to the command. " +
                      AssistantLanguage.PROMPT_VALIDATE_HSL_VEHICLE_KEY.value().formatted(
                          HslReviewTarget.VEHICLE_KEY_PATTERN
                      ) +
                      " " +
                      AssistantLanguage.PROMPT_HANDLE_SOURCE_FOLLOW_UP.value() +
                      " "
                    : "") +
                "USER_ONLY fields must be resolved from the current message, prior user answers or confirmed facts; catalogue membership alone is not a user choice. Ask when their meaning remains missing. " +
                "QUESTION.missingFields uses declared parameterRules only; missing domain data uses a registered loader. " +
                "Resource labels/UUIDs are not permission; never invent observations or integrations."
        );
    }

    private JsonNode output(String id, String version, JsonNode command) {
        var outputSchema = validator.projection("stepResponse");
        var commandProperties = (ObjectNode) outputSchema.at("/$defs/command/properties");
        commandProperties.set(
            "schemaId",
            mapper.valueToTree(Map.of("const", id + ":command:" + version))
        );
        commandProperties.set("schemaVersion", mapper.valueToTree(Map.of("const", version)));
        commandProperties.set("payload", command.deepCopy());
        return outputSchema;
    }

    private void addLoaders(
        AgentTool tool,
        boolean dashboard,
        Map<String, String> loaderSchemas,
        Map<String, JsonNode> schemas
    ) {
        domain
            .stream()
            .filter(def ->
                def.id().equals(PrivateKnowledgeSearchLoader.ID) ||
                def.id().equals(PrivateKnowledgeSearchLoader.RESOLVE) ||
                def.id().equals(NativeSourceCaptureLoader.ID)
                    ? tool == AgentTool.CREATE_ALERT_RULE
                    : !dashboard || DashboardSkillContract.loaderIds().contains(def.id())
            )
            .forEach(def -> {
                loaderSchemas.put(def.id(), def.argumentsSchemaId());
                schemas.put(def.argumentsSchemaId(), def.argumentsSchema());
            });
        loaderSchemas.put(
            ContextLoaderIds.WORKFLOW_CONTEXT,
            ContextLoaderIds.WORKFLOW_ARGUMENTS_SCHEMA
        );
        schemas.put(ContextLoaderIds.WORKFLOW_ARGUMENTS_SCHEMA, workflowArguments());
        loaderSchemas.put(
            ContextLoaderIds.CONVERSATION_HISTORY,
            ContextLoaderIds.CONVERSATION_ARGUMENTS_SCHEMA
        );
        schemas.put(ContextLoaderIds.CONVERSATION_ARGUMENTS_SCHEMA, conversationArguments());
    }

    private JsonNode workflowArguments() {
        return mapper.valueToTree(
            Map.of(
                "type",
                "object",
                "properties",
                Map.of(
                    "deviceIds",
                    Map.of(
                        "type",
                        "array",
                        "maxItems",
                        PrimarySkillLimits.MAX_WORKFLOW_CONTEXT_DEVICES,
                        "items",
                        Map.of("type", "string", "format", "uuid")
                    )
                ),
                "additionalProperties",
                false
            )
        );
    }

    private JsonNode conversationArguments() {
        return mapper.valueToTree(
            Map.of(
                "type",
                "object",
                "properties",
                Map.of(
                    "limit",
                    Map.of(
                        "type",
                        "integer",
                        "minimum",
                        HistoryPagePolicy.MIN_MESSAGES,
                        "maximum",
                        HistoryPagePolicy.MAX_MESSAGES
                    )
                ),
                "required",
                List.of("limit"),
                "additionalProperties",
                false
            )
        );
    }

    private static String workflowDescription(String intent, AgentTool tool, JsonNode command) {
        if (!DashboardSkillContract.supports(intent)) {
            return description(tool);
        }
        var operations = new ArrayList<String>();
        for (var variant : command.at("/properties/operations/items/anyOf")) {
            operations.add(variant.at("/properties/op/enum/0").asText());
        }
        return (
            DashboardSkillGuide.purpose(intent) +
            " Supported skill operations: " +
            String.join(", ", operations) +
            ". inputKeys limits resource bindings only, not the supported user changes. Pass domain details through the exact message/history to this skill."
        );
    }

    private static String description(AgentTool tool) {
        if (tool == AgentTool.UPDATE_DASHBOARD_DRAFT) {
            return "Change an actual already-created dashboard draft on the same dashboardId. Requires an executed reviewed base and fresh current draft/revision. Never substitute CREATE_DASHBOARD or a copy. Use this for edits after creation, not refinement of an unexecuted review.";
        }
        return switch (tool) {
            case UPDATE_VEHICLE_MONITORING -> "Change monitoring in Vehicles through shared owner reviews.";
            case CREATE_NATIVE_TABLE -> "Create a new native data table through reviewed owner schema creation.";
            case APPLY_SOURCE_MAPPING -> "Apply a reviewed source mapping.";
            case
                CREATE_DASHBOARD,
                UPDATE_DASHBOARD_DRAFT -> "Create a dashboard for selected existing devices or confirmed created devices; refine its unexecuted review, widgets, names, layout, settings or undo. This step reads actual telemetry/source capabilities itself. A dashboard does not require a CREATE_DEVICE or CREATE_DATA_SOURCE step for an existing selected device.";
            case CREATE_DEVICE -> "Create a NEW device record, with catalogue type and optional location/manufacturer/model. Use only when the user requests a new device; existing selected devices already exist.";
            case CREATE_DATA_SOURCE -> "Connect the installed HSL_HFP source to an authorized existing/just-created VEHICLE using provider=HSL_HFP, mode=bus|tram and exact vehicleKey. Requires deviceSetupCapabilities=HSL_HFP. Never invent an arbitrary MQTT connection. This is a separate reviewed step/receipt; never add it just to visualize existing telemetry.";
            case CREATE_SIMULATOR_CONFIG -> "Prepare simulator configuration for a specified existing device and source.";
            case VALIDATE_SIMULATOR_YAML -> "Validate user-provided simulator YAML without starting a simulation.";
            case CREATE_ALERT_RULE -> "Create a new alert rule with a supported ruleType, conditionType, metric, limit, delay, recovery, named recipients and optional severity/device scope. One rule covers one device; use a separate step for each further device.";
            case UPDATE_ALERT_RULE -> "Change an existing alert rule: name, metric, limit, severity, delay, automatic recovery, recipients, or switch it on or off. This step finds the rule by name, device or meaning itself. It cannot delete a rule or move it to another device.";
            case LIST_ALERT_RULES -> "List existing alert rules of the account or of one device with condition, delay, severity, recipients and whether each is on. Use it for questions about which rules or warnings are set up. No data mutation.";
            case LIST_ALERTS -> "List alerts: by default the current ones that are open or acknowledged, otherwise by state, severity, device or period. Use it for questions about what is wrong now, active alerts or alert history. No data mutation.";
            case ACKNOWLEDGE_ALERT -> "Mark one current alert as seen and taken into work. It stays active. This step finds the alert itself. Use a separate step for each alert.";
            case RESOLVE_ALERT -> "Close one current alert by hand, optionally with the reason that the user gave. This step finds the alert itself. Use a separate step for each alert.";
            case TEST_ALERT_RULE -> "Test an alert rule against a telemetry interval without creating a new rule.";
            case EXPLAIN_ALERT -> "Explain why one alert opened: its rule, stored reading, state and who was notified with which outcome. This step finds the alert itself. It never confirms a cause or predicts a failure. No data mutation.";
            case OPEN_TELEMETRY_WINDOW -> "Open a read-only telemetry window for a specified existing device, metric and interval.";
            case READ_LATEST_TELEMETRY -> "Read the latest persisted measurement of a requested numeric metric for an existing device. Return exact owner value, unit, observation/as-of time and freshness in the conversation. Use this for latest-reading questions; OPEN_TELEMETRY_WINDOW is navigation only. No data mutation.";
            case CHECK_CONNECTION -> "Check whether an existing device's own sources deliver readings: settings required, waiting for the first reading, receiving, stale or simulated. Use it for questions about connection, first data or an offline source. Readings of another device or source never confirm it. No data mutation.";
            case EXPLAIN_TELEMETRY_INTERVAL -> "Explain what one metric of an existing device did in a stated time interval, from stored values with units, times and gaps, optionally against a threshold. It reports observations and never predicts a failure or confirms a cause. No data mutation.";
            case CREATE_DEMO_DEVICE -> "Create a NEW temporary demonstration device with simulated readings, only when demonstration data is requested. profile is one of FRIDGE, AIR_CONDITIONER, BOILER, PUMP, HEATER, GENERIC_APPLIANCE; omit it to follow the device type. The simulation starts after confirmation unless startImmediately=false.";
            case START_SIMULATION -> "Start an existing device's configured simulation, only when requested.";
            case STOP_SIMULATION -> "Stop an existing device's simulation, only when requested.";
        };
    }

    private static List<String> required(AgentTool tool) {
        return switch (tool) {
            case CREATE_DEVICE, CREATE_DEMO_DEVICE -> List.of("name", "type");
            case CREATE_DATA_SOURCE -> List.of("deviceId", "provider", "mode", "vehicleKey");
            case CREATE_SIMULATOR_CONFIG -> List.of("deviceId", "dataSourceId");
            case
                START_SIMULATION,
                STOP_SIMULATION,
                OPEN_TELEMETRY_WINDOW,
                READ_LATEST_TELEMETRY,
                CHECK_CONNECTION -> List.of("deviceId");
            case EXPLAIN_TELEMETRY_INTERVAL -> List.of("deviceId", "from", "to");
            case VALIDATE_SIMULATOR_YAML -> List.of("yamlConfig");
            case EXPLAIN_ALERT, ACKNOWLEDGE_ALERT, RESOLVE_ALERT -> List.of(AlertChoices.ALERT_ID);
            case UPDATE_ALERT_RULE -> List.of(AlertChoices.RULE_ID);
            case CREATE_ALERT_RULE, TEST_ALERT_RULE -> List.of(
                "name",
                "metric",
                "ruleType",
                "conditionType"
            );
            default -> List.of();
        };
    }

    private static Map<String, String> fields(AgentTool tool) {
        String[] names = switch (tool) {
            case
                CREATE_NATIVE_TABLE,
                APPLY_SOURCE_MAPPING,
                UPDATE_VEHICLE_MONITORING -> new String[] {};
            case CREATE_DEVICE -> new String[] {
                "name",
                "type",
                "locationId",
                "manufacturer",
                "model",
                HslReviewTarget.CREATE_MODE_FIELD,
                HslReviewTarget.CREATE_KEY_FIELD,
            };
            case CREATE_DASHBOARD, UPDATE_DASHBOARD_DRAFT -> new String[] {
                "deviceId",
                "deviceIds",
                "sourceId",
                "name",
                "period",
            };
            case CREATE_DATA_SOURCE -> new String[] {
                "deviceId",
                "provider",
                "mode",
                "vehicleKey",
            };
            case CREATE_SIMULATOR_CONFIG, VALIDATE_SIMULATOR_YAML -> new String[] {
                "deviceId",
                "dataSourceId",
                "yamlConfig",
                "profile",
                "protocol",
                "sourceId",
            };
            case CREATE_ALERT_RULE -> new String[] {
                "deviceId",
                "name",
                "metric",
                "ruleType",
                "conditionType",
                "threshold",
                "thresholdUnit",
                "severity",
                "enabled",
                ThresholdWindowEvent.OPENING_DELAY_SECONDS,
                ThresholdWindowEvent.AUTO_RECOVERY,
                AlertRuleReview.CHANNEL_IDS,
                AlertRuleReview.ALL_CHANNELS,
            };
            case UPDATE_ALERT_RULE -> new String[] {
                AlertChoices.RULE_ID,
                "name",
                "metric",
                "conditionType",
                "threshold",
                "thresholdUnit",
                "severity",
                "enabled",
                ThresholdWindowEvent.OPENING_DELAY_SECONDS,
                ThresholdWindowEvent.AUTO_RECOVERY,
                AlertRuleReview.CHANNEL_IDS,
                AlertRuleReview.ALL_CHANNELS,
            };
            case LIST_ALERT_RULES -> new String[] { "deviceId", "enabled" };
            case LIST_ALERTS -> new String[] { "deviceId", "status", "severity", "from", "to" };
            case TEST_ALERT_RULE -> new String[] {
                "deviceId",
                "name",
                "metric",
                "ruleType",
                "conditionType",
                "threshold",
                "thresholdUnit",
                "severity",
                "from",
                "to",
            };
            case EXPLAIN_ALERT, ACKNOWLEDGE_ALERT -> new String[] { AlertChoices.ALERT_ID };
            case RESOLVE_ALERT -> new String[] { AlertChoices.ALERT_ID, AlertActions.REASON };
            case OPEN_TELEMETRY_WINDOW -> new String[] { "deviceId", "metric", "from", "to" };
            case READ_LATEST_TELEMETRY -> new String[] { "deviceId", "metric" };
            case CHECK_CONNECTION -> new String[] { "deviceId" };
            case EXPLAIN_TELEMETRY_INTERVAL -> new String[] {
                "deviceId",
                "metric",
                "from",
                "to",
                "threshold",
                "possibleCauses",
            };
            case CREATE_DEMO_DEVICE -> new String[] {
                "name",
                "type",
                "profile",
                "startImmediately",
            };
            case START_SIMULATION, STOP_SIMULATION -> new String[] { "deviceId" };
        };
        var result = new LinkedHashMap<String, String>();
        for (String name : names) {
            result.put(name, parameterType(tool, name));
        }
        return result;
    }

    private static String parameterType(AgentTool tool, String name) {
        boolean dashboard =
            tool == AgentTool.CREATE_DASHBOARD || tool == AgentTool.UPDATE_DASHBOARD_DRAFT;
        if (dashboard && name.equals("sourceId")) {
            return "source-id";
        }
        return switch (name) {
            case "deviceId" -> "device-id";
            case "dataSourceId" -> "source-id";
            case "ruleId" -> "rule-id";
            case "alertId" -> "alert-id";
            case "locationId" -> "location-id";
            default -> {
                if (ARRAY_FIELDS.contains(name)) {
                    yield "array";
                }
                if (NUMBER_FIELDS.contains(name)) {
                    yield "number";
                }
                yield BOOLEAN_FIELDS.contains(name) ? "boolean" : "string";
            }
        };
    }
}
