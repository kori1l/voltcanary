package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.adapter.PlanningContextRead;
import com.voltcanary.aiagent.domain.AiAgentFailure;
import com.voltcanary.aiagent.i18n.AssistantLanguage;
import com.voltcanary.aiagent.json.StableOrder;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.port.TraceStatus;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Prepared;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.ResourceRef;
import com.voltcanary.aiagent.settings.AiAgentProperties;
import com.voltcanary.aiagent.trace.AssistantTrace;
import com.voltcanary.common.business.dashboard.DashboardDataFamily;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.common.events.device.DeviceStatus;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class DashboardPlanningContext {

    private static final int MAX_SELECTED_DEVICES = 20;
    /** Input key: references by device ID that this step has already shown to the model. */
    static final String OFFERED_DEVICE_REFS = "offeredDeviceRefs";
    private static final int MAX_CATALOGUE_ENTRIES = 100;
    private static final int FIRST_CATALOGUE_OFFSET = 0;
    private static final String ACTIVE_DEVICE_CATALOGUE_PATH =
        "/devices?status=" +
        DeviceStatus.ACTIVE.name() +
        "&limit=" +
        MAX_CATALOGUE_ENTRIES +
        "&offset=";
    /** Names in the description of a device, with the field of the data choice that supplies each. */
    private static final Map<String, String> METRIC_FIELDS = Map.of("name", "key", "unit", "unit");
    private static final Map<String, String> VEHICLE_FIELDS = Map.of(
        "key",
        "key",
        "label",
        "label",
        "type",
        "valueType",
        "unit",
        "unit",
        "sourceId",
        "sourceLabel"
    );

    private final RestClient devices;
    private final RestClient dashboards;
    private final PlanningInputGuard guard;
    private final ObjectMapper mapper;
    private final WidgetTypeDescriptions descriptions;
    private final AiAgentProperties properties;

    public DashboardPlanningContext(
        AiAgentProperties properties,
        RestClient.Builder builder,
        PlanningInputGuard guard,
        ObjectMapper mapper
    ) {
        this.mapper = mapper;
        this.descriptions = new WidgetTypeDescriptions(mapper);
        this.properties = properties;
        devices = builder.clone().baseUrl(properties.getServices().getDeviceBaseUrl()).build();
        dashboards = builder
            .clone()
            .baseUrl(properties.getServices().getDashboardBaseUrl())
            .build();
        this.guard = guard;
    }

    public boolean requested(String message) {
        return recognizesDashboard(message);
    }

    public static boolean recognizesDashboard(String message) {
        return (
            !DeviceTaskContext.requested(message) &&
            message.matches(AssistantLanguage.PATTERN_DASHBOARD_REQUEST.value())
        );
    }

    public Prepared enrich(Prepared base, Map<String, Object> input, String authorization) {
        Map<String, Object> supplied = input == null ? Map.of() : input;
        Map<String, Object> context = new LinkedHashMap<>();
        addRequest(context, base, supplied);
        List<ResourceRef> refs = new ArrayList<>(base.refs());
        context.put("dashboardTemplates", templates(refs, authorization));
        context.put("dashboardWidgetTypes", widgetTypes(refs, authorization));
        addRetainedWork(context, supplied);
        Set<UUID> selected = selectedDevices(base, supplied);
        List<JsonNode> candidates = selected.isEmpty()
            ? deviceCatalogue(authorization)
            : selected
                  .stream()
                  .map(id -> read(devices, "/devices/" + id, authorization))
                  .toList();
        List<Map<String, Object>> choices = new ArrayList<>();
        Map<String, String> currentDeviceRefs = new LinkedHashMap<>();
        for (JsonNode device : candidates) {
            var choice = deviceChoice(refs, device, supplied);
            String id = device.path("id").asText();
            currentDeviceRefs.put(id, String.valueOf(choice.get("ref")));
            if (!selected.isEmpty()) {
                choice.put("sources", sources(refs, id, authorization));
            }
            choices.add(choice);
        }
        context.put("dashboardDevices", choices);
        if (!selected.isEmpty()) {
            new DashboardCapabilityContext(dashboards).enrich(
                context,
                refs,
                List.copyOf(selected),
                currentDeviceRefs,
                supplied,
                authorization
            );
        }
        if (context.get("dashboardDataChoices") instanceof List<?> resolved) {
            for (var device : choices) {
                addMetricsAndFields(device, resolved, refs);
            }
        }
        var offeredRefs = choices
            .stream()
            .map(choice -> choice.get("ref"))
            .toList();
        context.put("selectedDashboardDeviceRefs", selected.isEmpty() ? List.of() : offeredRefs);
        if (supplied.get("previousDashboardIntent") instanceof Map<?, ?> previous) {
            context.put(
                "previousDashboardIntent",
                PreviousDashboardHint.of(previous, refs, currentDeviceRefs, offeredRefs)
            );
        }
        if (properties.isDashboardOperationsEnabled()) {
            DashboardOperationContext.compact(context);
        }
        inspect(context);
        recordSelection(context, refs, choices.size());
        return new Prepared(base.scope(), Map.copyOf(context), List.copyOf(refs));
    }

    private void addRequest(Map<String, Object> context, Prepared base, Map<String, Object> input) {
        if (properties.isDashboardOperationsEnabled()) {
            context.put("dashboardPlanningProtocol", DashboardOperationProtocol.VERSION);
        }
        if (input.get("dashboardTurnId") instanceof String turn) {
            context.put("dashboardTurnId", turn);
        }
        if (input.get("conversationSelection") instanceof Map<?, ?> selection) {
            context.put("conversationSelection", selection);
        }
        if (input.get("pendingDashboardChangeIds") instanceof List<?> ids) {
            context.put("pendingDashboardChangeIds", ids);
        }
        if (base.context().get("name") instanceof String name) {
            context.put("name", name);
        }
        if (base.context().get("priorAssistantQuestion") instanceof String question) {
            context.put("priorAssistantQuestion", question);
        }
        if (base.context().get("clarificationAnswers") instanceof List<?> answers) {
            context.put("clarificationAnswers", answers);
        }
    }

    private List<Map<String, Object>> templates(List<ResourceRef> refs, String authorization) {
        List<Map<String, Object>> templates = new ArrayList<>();
        for (JsonNode template : array(read(dashboards, "/dashboard-templates", authorization))) {
            if (!template.path("available").asBoolean()) {
                continue;
            }
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("name", template.path("title").asText());
            summary.put("version", template.path("version").asInt());
            summary.put("period", template.path("period").asText());
            List<Map<String, Object>> panels = new ArrayList<>();
            for (JsonNode panel : template.path("panels")) {
                Map<String, Object> description = new LinkedHashMap<>();
                for (String field : List.of("key", "type", "title", "metric", "unit")) {
                    if (panel.hasNonNull(field)) {
                        description.put(field, panel.path(field).asText());
                    }
                }
                panels.add(description);
            }
            summary.put("panels", panels);
            templates.add(
                entry(refs, PlanningResourceKind.TEMPLATE, template.path("id").asText(), summary)
            );
        }
        return templates;
    }

    private List<Map<String, Object>> widgetTypes(List<ResourceRef> refs, String authorization) {
        List<Map<String, Object>> widgetTypes = new ArrayList<>();
        for (JsonNode widget : array(
            read(dashboards, "/dashboards/composition/widget-types", authorization)
        )) {
            widgetTypes.add(descriptions.describe(widget));
            if (properties.isDashboardOperationsEnabled()) {
                refs.add(widgetDescriptor(widget));
            }
        }
        return widgetTypes;
    }

    private ResourceRef widgetDescriptor(JsonNode widget) {
        JsonNode settings = widget.path("capabilities").path("settings");
        return new ResourceRef(
            "widget-" + widget.path("type").asText(),
            PlanningResourceKind.WIDGET_DESCRIPTOR,
            widget.path("type").asText(),
            settings.isArray()
                ? Map.of("settings", mapper.convertValue(settings, List.class))
                : Map.of()
        );
    }

    private static void addRetainedWork(Map<String, Object> context, Map<String, Object> input) {
        for (String key : List.of(
            "originalDashboardRequest",
            "pendingDashboardChange",
            "compositionRepair"
        )) {
            if (input.get(key) != null) {
                context.put(key, input.get(key));
            }
        }
        if (input.get("priorSuggestedValues") instanceof Map<?, ?> suggestions) {
            context.put("priorSuggestedValues", suggestions);
        }
        if (input.get("dashboardReviewVersions") instanceof List<?> versions) {
            context.put("dashboardReviewVersions", versions);
        }
    }

    private static Set<UUID> selectedDevices(Prepared base, Map<String, Object> input) {
        Set<UUID> selected = new LinkedHashSet<>();
        Object supplied = input.get("deviceIds");
        if (supplied != null) {
            if (
                !(supplied instanceof Collection<?> ids) ||
                ids.isEmpty() ||
                ids.size() > MAX_SELECTED_DEVICES
            ) {
                throw invalid(
                    "Choose between one and " + MAX_SELECTED_DEVICES + " device selections"
                );
            }
            for (Object id : ids) {
                selected.add(uuid(id));
            }
            if (selected.size() != ((Collection<?>) supplied).size()) {
                throw invalid("Select each device once");
            }
        }
        if (base.context().get("deviceId") != null) {
            selected.add(uuid(base.context().get("deviceId")));
        }
        if (selected.size() > MAX_SELECTED_DEVICES) {
            throw invalid("At most " + MAX_SELECTED_DEVICES + " selected devices");
        }
        return selected;
    }

    private List<JsonNode> deviceCatalogue(String authorization) {
        JsonNode values = array(
            read(devices, ACTIVE_DEVICE_CATALOGUE_PATH + FIRST_CATALOGUE_OFFSET, authorization)
        );
        if (
            values.size() == MAX_CATALOGUE_ENTRIES &&
            !array(
                read(devices, ACTIVE_DEVICE_CATALOGUE_PATH + MAX_CATALOGUE_ENTRIES, authorization)
            ).isEmpty()
        ) {
            throw invalid(
                "Narrow the dashboard device selection; catalogue exceeds " +
                    MAX_CATALOGUE_ENTRIES +
                    " candidates"
            );
        }
        List<JsonNode> candidates = new ArrayList<>();
        values.forEach(candidates::add);
        return candidates;
    }

    private static Map<String, Object> deviceChoice(
        List<ResourceRef> refs,
        JsonNode device,
        Map<String, Object> input
    ) {
        return StableOrder.copy(
            deviceEntry(
                refs,
                device.path("id").asText(),
                Map.of("name", device.path("name").asText(), "type", device.path("type").asText()),
                input
            )
        );
    }

    private List<Map<String, Object>> sources(
        List<ResourceRef> refs,
        String device,
        String authorization
    ) {
        List<Map<String, Object>> sources = new ArrayList<>();
        for (JsonNode source : array(
            read(devices, "/devices/" + device + "/data-sources", authorization)
        )) {
            if (
                !source.path("enabled").asBoolean(true) ||
                !SourceStatus.ACTIVE.name().equals(
                    source.path("status").asText(SourceStatus.ACTIVE.name())
                )
            ) {
                continue;
            }
            sources.add(
                entry(
                    refs,
                    PlanningResourceKind.SOURCE,
                    source.path("id").asText(),
                    Map.of("deviceId", device, "name", source.path("sourceType").asText())
                )
            );
        }
        return sources;
    }

    private static void addMetricsAndFields(
        Map<String, Object> device,
        List<?> choices,
        List<ResourceRef> refs
    ) {
        var metrics = new ArrayList<Map<String, Object>>();
        var fields = new ArrayList<Map<String, Object>>();
        for (Object item : choices) {
            if (
                item instanceof Map<?, ?> data &&
                Objects.equals(device.get("ref"), data.get("deviceRef"))
            ) {
                DashboardDataFamily family = DashboardCapabilityContext.readFamily(data);
                if (data.get("key") == null) {
                    continue;
                }
                if (family == DashboardDataFamily.REGISTERED_NUMERIC_METRIC) {
                    metrics.add(
                        entry(
                            refs,
                            PlanningResourceKind.METRIC,
                            String.valueOf(data.get("key")),
                            present(data, METRIC_FIELDS)
                        )
                    );
                } else if (family == DashboardDataFamily.RECORDED_VEHICLE_FIELD) {
                    fields.add(present(data, VEHICLE_FIELDS));
                }
            }
        }
        device.put("metrics", List.copyOf(metrics));
        device.put("fields", List.copyOf(fields));
    }

    /** The described fields under their names for the model. Metadata that the owner omits is left out. */
    private static Map<String, Object> present(Map<?, ?> data, Map<String, String> fields) {
        var result = new HashMap<String, Object>();
        fields.forEach((name, field) -> {
            if (data.get(field) != null) {
                result.put(name, data.get(field));
            }
        });
        return Map.copyOf(result);
    }

    private void inspect(Map<String, Object> context) {
        // The owner contract is larger than untrusted user input. Keep both separately bounded and secret-scanned.
        guard.inspectWidgetCatalogue(context.get("dashboardWidgetTypes"));
        var guardedContext = new LinkedHashMap<>(context);
        guardedContext.remove("dashboardWidgetTypes");
        guard.inspect(guardedContext);
    }

    private static void recordSelection(
        Map<String, Object> context,
        List<ResourceRef> refs,
        int deviceCount
    ) {
        AssistantTrace.event(
            "SELECTION",
            TraceStatus.OBSERVED,
            null,
            Map.of(
                "selectedDeviceRefs",
                context.getOrDefault("selectedDashboardDeviceRefs", List.of()),
                "availableDeviceCount",
                deviceCount,
                "resourceIds",
                refs
                    .stream()
                    .filter(
                        ref ->
                            ref.kind() == PlanningResourceKind.DEVICE ||
                            ref.kind() == PlanningResourceKind.SOURCE
                    )
                    .map(ref ->
                        Map.of(
                            "kind",
                            ref.kind().wireValue(),
                            "id",
                            ref.resourceId(),
                            "ref",
                            ref.ref()
                        )
                    )
                    .toList()
            )
        );
        AssistantTrace.event(
            "CAPABILITIES",
            TraceStatus.SUCCEEDED,
            null,
            Map.of(
                "dashboardDevices",
                context.getOrDefault("dashboardDevices", List.of()),
                "selectedDeviceRefs",
                context.getOrDefault("selectedDashboardDeviceRefs", List.of()),
                "widgetTypes",
                context.getOrDefault("dashboardWidgetTypes", List.of())
            )
        );
    }

    /** A device already offered in this step keeps the reference the model has seen. */
    private static Map<String, Object> deviceEntry(
        List<ResourceRef> refs,
        String id,
        Map<String, Object> summary,
        Map<String, Object> input
    ) {
        if (
            !(input.get(OFFERED_DEVICE_REFS) instanceof Map<?, ?> offered) ||
            !(offered.get(id) instanceof String ref)
        ) {
            return entry(refs, PlanningResourceKind.DEVICE, id, summary);
        }
        refs.add(new ResourceRef(ref, PlanningResourceKind.DEVICE, id, Map.copyOf(summary)));
        var entry = StableOrder.copy(summary);
        entry.put("ref", ref);
        return entry;
    }

    private static Map<String, Object> entry(
        List<ResourceRef> refs,
        PlanningResourceKind kind,
        String id,
        Map<String, Object> summary
    ) {
        var ref = new ResourceRef(UUID.randomUUID().toString(), kind, id, Map.copyOf(summary));
        refs.add(ref);
        var entry = new LinkedHashMap<>(summary);
        entry.put("ref", ref.ref());
        return Map.copyOf(entry);
    }

    private static UUID uuid(Object id) {
        try {
            return UUID.fromString(String.valueOf(id));
        } catch (IllegalArgumentException invalid) {
            throw invalid("Invalid device selection");
        }
    }

    private static JsonNode array(JsonNode values) {
        if (values == null || !values.isArray() || values.size() > MAX_CATALOGUE_ENTRIES) {
            throw invalid("Catalogue unavailable or exceeds " + MAX_CATALOGUE_ENTRIES + " entries");
        }
        return values;
    }

    private static JsonNode read(RestClient client, String path, String authorization) {
        return PlanningContextRead.read(client, path, authorization, false);
    }

    private static ApplicationFailure invalid(String reason) {
        return AiAgentFailure.DASHBOARD_SELECTION_INVALID.because(reason);
    }
}
