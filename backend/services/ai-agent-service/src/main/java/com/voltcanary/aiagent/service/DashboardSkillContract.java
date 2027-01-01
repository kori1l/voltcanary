package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.adapter.ScopedDomainLoaderId;
import com.voltcanary.aiagent.domain.DashboardEditScope;
import com.voltcanary.aiagent.domain.DashboardOperation;
import com.voltcanary.aiagent.orchestration.context.ContextLoaderIds;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Model-facing forms of the existing operation protocol; domain records/compiler stay unchanged. */
public final class DashboardSkillContract {

    public static final String CREATE = "CREATE_DASHBOARD";
    public static final String REFINE = "REFINE_DASHBOARD_REVIEW";
    public static final String UPDATE = "UPDATE_DASHBOARD_DRAFT";
    public static final String VERSION = "2";
    private static final Set<String> CREATION_OPERATIONS = Set.of(
        "rename_dashboard",
        "show_map",
        "show_current",
        "show_history",
        "add_note",
        DashboardOperation.LEAVE_EMPTY,
        "place_widgets",
        "resize_widgets",
        "set_presentation",
        "rename_widget",
        "set_period"
    );

    private static final String RENAME_DASHBOARD = "rename_dashboard";
    private static final int SINGLE_OPERATION = 1;

    private DashboardSkillContract() {}

    public static boolean supports(String intent) {
        return Set.of(CREATE, REFINE, UPDATE).contains(intent);
    }

    public static JsonNode schema(ObjectMapper mapper, String intent) {
        var schema = project(
            mapper,
            intent,
            mapper.valueToTree(DashboardOperationSchema.envelope())
        );
        DashboardOperationGoals.allow(mapper, schema);
        return schema;
    }

    /** The exact step contract, including goal references when several goals are open. */
    static JsonNode schema(
        ObjectMapper mapper,
        String intent,
        Map<String, Object> context,
        DashboardGoalScope goals
    ) {
        var schema = schema(mapper, intent, context);
        if (goals.needsBinding()) {
            DashboardOperationGoals.require(mapper, schema, goals.open());
        }
        return schema;
    }

    public static JsonNode schema(ObjectMapper mapper, String intent, Map<String, Object> context) {
        var scoped = new LinkedHashMap<>(context);
        scoped.putIfAbsent("dashboardDataChoices", List.of());
        var schema = project(
            mapper,
            intent,
            mapper.valueToTree(DashboardOperationSchema.envelope(scoped))
        );
        if (DashboardEditScope.of(context) == DashboardEditScope.NAME_ONLY) {
            nameOnly(schema);
        }
        if (context.get("requestedDashboardName") instanceof String name) {
            for (var variant : schema.at("/properties/operations/items/anyOf")) {
                if ("rename_dashboard".equals(variant.at("/properties/op/enum/0").asText())) {
                    ((ObjectNode) variant.at("/properties/name")).putArray("enum").add(name);
                }
            }
        }
        return schema;
    }

    /** Without an accepted composition the only lossless edit is the dashboard's own name. */
    private static void nameOnly(JsonNode schema) {
        var operations = (ObjectNode) schema.at("/properties/operations");
        operations.put("maxItems", SINGLE_OPERATION);
        var variants = (ArrayNode) operations.at("/items/anyOf");
        for (int index = variants.size() - 1; index >= 0; index--) {
            if (
                !RENAME_DASHBOARD.equals(variants.get(index).at("/properties/op/enum/0").asText())
            ) {
                variants.remove(index);
            }
        }
    }

    private static JsonNode project(ObjectMapper mapper, String intent, JsonNode original) {
        if (!supports(intent)) {
            throw new IllegalArgumentException("UNKNOWN_DASHBOARD_SKILL");
        }
        var schema = original.<ObjectNode>deepCopy();
        if (!CREATE.equals(intent)) {
            var unavailable = UPDATE.equals(intent)
                ? Set.of(DashboardOperation.KEEP_REVIEW, DashboardOperation.LEAVE_EMPTY)
                : Set.of(DashboardOperation.LEAVE_EMPTY);
            var variants = mapper.createArrayNode();
            for (var variant : schema.at("/properties/operations/items/anyOf")) {
                if (!unavailable.contains(variant.at("/properties/op/enum/0").asText())) {
                    variants.add(variant);
                }
            }
            ((ObjectNode) schema.at("/properties/operations/items")).set("anyOf", variants);
            return schema;
        }
        var variants = mapper.createArrayNode();
        for (var originalVariant : schema.at("/properties/operations/items/anyOf")) {
            var variant = originalVariant.<ObjectNode>deepCopy();
            String op = variant.at("/properties/op/enum/0").asText();
            if (!CREATION_OPERATIONS.contains(op)) {
                continue;
            }
            restrictToCreation(mapper, op, variant);
            variants.add(variant);
        }
        ((ObjectNode) schema.at("/properties/operations/items")).set("anyOf", variants);
        var operations = (ObjectNode) schema.at("/properties/operations");
        requireNamedDashboard(operations);
        return schema;
    }

    /** A new dashboard has no stored widgets: every reference is one made in the same request. */
    private static void restrictToCreation(ObjectMapper mapper, String op, ObjectNode variant) {
        var properties = (ObjectNode) variant.path("properties");
        if (op.startsWith("show_")) {
            properties.remove("widgetKey");
            removeRequired(variant, "widgetKey");
        } else if (op.equals("rename_widget")) {
            properties.remove("widgetKey");
            removeRequired(variant, "widgetKey");
            properties.set("target", localReference(mapper));
            variant.withArray("required").add("target");
        }
        if (properties.has("targets")) {
            properties
                .putObject("targets")
                .put("type", "array")
                .put("minItems", 1)
                .put("maxItems", 12)
                .set("items", localReference(mapper));
        }
        // set_period uses an empty target list for the whole new dashboard.
        if (op.equals("set_period")) {
            properties
                .putObject("targets")
                .putArray("anyOf")
                .add(mapper.createObjectNode().put("type", "null"))
                .add(
                    mapper
                        .createObjectNode()
                        .put("type", "array")
                        .put("maxItems", 12)
                        .set("items", localReference(mapper))
                );
        }
        if (
            properties.has("anchor") &&
            !properties.path("anchor").path("type").asText().equals("null")
        ) {
            properties.set("anchor", localReference(mapper));
        }
    }

    private static void requireNamedDashboard(ObjectNode operations) {
        operations.put(
            "description",
            "For PREPARED creation, start with exactly one rename_dashboard operation. " +
                "Its name is the exact supplied dashboard name or a short proposed name, up to 80 characters. " +
                "Include at least one widget and keep the resulting dashboard within 12 widgets. " +
                "Only if the user explicitly asks for an empty dashboard, use leave_empty and no widget operation. " +
                "If asking for a required name, return QUESTION without operations."
        );
        operations
            .putObject("contains")
            .put("type", "object")
            .putObject("properties")
            .putObject("op")
            .put("const", "rename_dashboard");
        operations.withObject("/contains").putArray("required").add("op");
        operations.put("minContains", 1).put("maxContains", 1);
        var widget = operations
            .putArray("allOf")
            .addObject()
            .putObject("contains")
            .put("type", "object");
        widget.putArray("required").add("op");
        widget
            .putObject("properties")
            .putObject("op")
            .putArray("enum")
            .add("show_map")
            .add("show_current")
            .add("show_history")
            .add("add_note")
            .add(DashboardOperation.LEAVE_EMPTY);
    }

    private static ObjectNode localReference(ObjectMapper mapper) {
        return mapper
            .createObjectNode()
            .put("type", "string")
            .put("pattern", "^@[A-Za-z][A-Za-z0-9_-]{0,39}$");
    }

    private static void removeRequired(ObjectNode schema, String field) {
        var required = schema.withArray("required");
        for (int index = required.size() - 1; index >= 0; index--) {
            if (required.get(index).asText().equals(field)) {
                required.remove(index);
            }
        }
    }

    /** Validates references before the owning composition HTTP call. Unknown keys never become creations. */
    public static void validate(
        ObjectMapper mapper,
        ProtocolValidator validator,
        String intent,
        JsonNode payload,
        Map<String, Object> context
    ) {
        validate(validator, intent, payload, context, schema(mapper, intent, context));
    }

    static void validate(
        ObjectMapper mapper,
        ProtocolValidator validator,
        String intent,
        JsonNode payload,
        Map<String, Object> context,
        DashboardGoalScope goals
    ) {
        validate(validator, intent, payload, context, schema(mapper, intent, context, goals));
    }

    private static void validate(
        ProtocolValidator validator,
        String intent,
        JsonNode payload,
        Map<String, Object> context,
        JsonNode scopedSchema
    ) {
        if (CREATE.equals(intent) && !(context.get("dashboardDataChoices") instanceof List<?>)) {
            throw new IllegalArgumentException(
                "DASHBOARD_DISCOVERY_REQUIRED: return NEED_CONTEXT with workflow.context:args:1 and arguments.deviceIds containing the requested device UUIDs (or [] when none is known). Omit command until discovery completes; a note is not a substitute for missing data context."
            );
        }
        var dataRefs = new HashSet<String>();
        if (context.get("dashboardDataChoices") instanceof List<?> choices) {
            for (var choice : choices) {
                if (
                    choice instanceof Map<?, ?> value && value.get("dataRef") instanceof String ref
                ) {
                    dataRefs.add(ref);
                }
            }
        }
        for (var operation : payload.path("operations")) {
            if (
                operation.hasNonNull("dataRef") &&
                !dataRefs.contains(operation.path("dataRef").asText())
            ) {
                throw new IllegalArgumentException(
                    "DASHBOARD_DATA_CONTEXT_REQUIRED: return outcome NEED_CONTEXT (omit command), requests=[{loaderId:'workflow.context',argumentsSchemaId:'workflow.context:args:1',arguments:{deviceIds:[<requested device UUIDs>]},cursor:null}]. After the load, use exact dashboardDataChoices[].dataRef; never invent a data reference."
                );
            }
        }
        WidgetDataCompatibility.validateReplacements(payload, context);
        validator.validateOperationDocument(
            scopedSchema,
            payload,
            scopedSchema,
            payload.path("operations")
        );
        var existing = new HashSet<String>();
        if (
            context.get("previousDashboardIntent") instanceof Map<?, ?> base &&
            base.get("widgets") instanceof List<?> widgets
        ) {
            for (var widget : widgets) {
                if (widget instanceof Map<?, ?> value && value.get("key") instanceof String key) {
                    existing.add(key);
                }
            }
        }
        var created = new HashSet<String>();
        var operationIds = new HashSet<String>();
        for (var operation : payload.path("operations")) {
            String id = operation.path("id").asText();
            if (!operationIds.add(id)) {
                throw new IllegalArgumentException("DUPLICATE_OPERATION_ID");
            }
            String op = operation.path("op").asText();
            if (operation.hasNonNull("widgetKey")) {
                requireTarget(operation.path("widgetKey").asText(), existing, created);
            }
            if (operation.hasNonNull("target")) {
                requireTarget(operation.path("target").asText(), existing, created);
            }
            if (operation.hasNonNull("anchor")) {
                requireTarget(operation.path("anchor").asText(), existing, created);
            }
            for (var target : operation.path("targets")) {
                if (
                    target.asText().equals("ALL") &&
                    op.equals("set_presentation") &&
                    operation.path("targets").size() == 1
                ) {
                    continue;
                }
                requireTarget(target.asText(), existing, created);
            }
            if (op.startsWith("show_") || op.equals("add_note")) {
                created.add(id);
            }
        }
    }

    private static void requireTarget(String key, Set<String> existing, Set<String> created) {
        if (key.startsWith("@")) {
            if (!created.contains(key.substring(1))) {
                throw new IllegalArgumentException("UNKNOWN_OR_FORWARD_LOCAL_WIDGET_REF");
            }
        } else if (!existing.contains(key)) {
            throw new IllegalArgumentException("UNKNOWN_WIDGET_KEY");
        }
    }

    /** Unique technical projection after validation; never infer intent from an unknown identifier. */
    public static Map<String, Object> domainPayload(
        ObjectMapper mapper,
        String intent,
        JsonNode payload
    ) {
        var normalized = (ObjectNode) DashboardOperationGoals.strip(payload);
        if (CREATE.equals(intent)) {
            for (var item : normalized.path("operations")) {
                var operation = (ObjectNode) item;
                if (operation.path("op").asText().startsWith("show_")) {
                    operation.putNull("widgetKey");
                }
                if (operation.path("op").asText().equals("rename_widget")) {
                    operation.set("widgetKey", operation.remove("target"));
                }
            }
        }
        return mapper.convertValue(normalized, new TypeReference<Map<String, Object>>() {});
    }

    public static Set<String> loaderIds() {
        return Set.of(
            ScopedDomainLoaderId.DEVICE_CATALOGUE.wireValue(),
            ContextLoaderIds.WORKFLOW_CONTEXT,
            ContextLoaderIds.CONVERSATION_HISTORY
        );
    }
}
