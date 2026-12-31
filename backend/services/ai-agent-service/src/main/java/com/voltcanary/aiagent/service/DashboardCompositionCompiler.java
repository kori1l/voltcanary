package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.config.AiAgentProperties;
import com.voltcanary.aiagent.domain.DashboardCompositionLimits;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Prepared;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.ResourceRef;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Resolves model references; the owning dashboard service compiles the real definition. */
public final class DashboardCompositionCompiler {

    private static final String SOURCE_BINDINGS = "sourceBindings";
    private static final String SOURCE_ID = "sourceId";
    private static final String EXTERNAL_SOURCE_ID = "externalSourceId";
    private static final Set<String> FIELDS = Set.of("name", "period", "deviceRefs", "widgets");
    static final Set<String> PANEL_FIELDS = Set.of(
        "key",
        "type",
        "title",
        "deviceRefs",
        "metric",
        "unit",
        "sourceRef",
        "visualization",
        "reducer",
        "text",
        "width",
        "height",
        "period",
        "showTitle",
        "showMapDetails",
        "showMapNotices",
        "compact",
        "vehicleField",
        "settings",
        "dataRef"
    );
    private final RestClient dashboards;
    private final ObjectMapper mapper;

    public DashboardCompositionCompiler(
        AiAgentProperties properties,
        RestClient.Builder builder,
        ObjectMapper mapper
    ) {
        dashboards = builder
            .clone()
            .baseUrl(properties.getServices().getDashboardBaseUrl())
            .build();
        this.mapper = mapper;
    }

    AgentPlan compile(
        AgentPlan plan,
        Prepared context,
        AgentAction proposed,
        String authorization
    ) {
        var values = proposed.parameters();
        if (!FIELDS.containsAll(values.keySet())) return question(
            plan,
            AssistantMessages.SPECIFY_THE_WIDGETS_WITHOUT_A_TEMPLATE_OR_TECHNICAL_FIELDS.text()
        );
        List<ResourceRef> devices = resolve(
            context,
            PlanningResourceKind.DEVICE,
            values.get("deviceRefs")
        );
        if (devices == null) return question(
            plan,
            AssistantMessages.SELECT_SPECIFIC_AVAILABLE_DEVICES_FOR_THE_DASHBOARD.text()
        );
        if (
            !(values.get("widgets") instanceof List<?> panels) ||
            panels.isEmpty() ||
            panels.size() > DashboardCompositionLimits.MAX_WIDGETS
        ) return question(plan, AssistantMessages.SELECT_1_TO_12_WIDGETS.text());
        var widgets = new ArrayList<Map<String, Object>>();
        for (Object item : panels) {
            if (
                !(item instanceof Map<?, ?> original) ||
                !PANEL_FIELDS.containsAll(original.keySet())
            ) return question(
                plan,
                AssistantMessages.THE_MODEL_COULD_NOT_PREPARE_VALID_WIDGET_SETTINGS_RETRY.text()
            );
            Map<?, ?> panel = DashboardDataReferences.resolve(original, context);
            for (String flag : List.of(
                "showTitle",
                "showMapDetails",
                "showMapNotices",
                "compact"
            )) {
                if (panel.get(flag) != null && !(panel.get(flag) instanceof Boolean)) {
                    return question(
                        plan,
                        AssistantMessages.THE_MODEL_SUPPLIED_INVALID_PRESENTATION_SETTINGS_RETRY_THE_REQUEST.text()
                    );
                }
            }
            var widget = new LinkedHashMap<String, Object>();
            for (String key : PANEL_FIELDS)
                if (
                    !Set.of("deviceRefs", "sourceRef", "dataRef").contains(key) &&
                    panel.get(key) != null
                ) widget.put(key, panel.get(key));
            if (panel.get("_resolvedDataChoiceId") != null) widget.put(
                "dataChoiceId",
                panel.get("_resolvedDataChoiceId")
            );
            if (panel.get("deviceRefs") != null) {
                var selection = resolve(
                    context,
                    PlanningResourceKind.DEVICE,
                    panel.get("deviceRefs")
                );
                if (
                    selection == null ||
                    !devices
                        .stream()
                        .map(ResourceRef::resourceId)
                        .toList()
                        .containsAll(selection.stream().map(ResourceRef::resourceId).toList())
                ) return question(
                    plan,
                    AssistantMessages.A_WIDGET_DEVICE_MUST_BELONG_TO_THE_SELECTED_DASHBOARD.text()
                );
                widget.put("deviceIds", selection.stream().map(ResourceRef::resourceId).toList());
            }
            if (panel.get("sourceRef") != null) {
                var source = context
                    .refs()
                    .stream()
                    .filter(
                        ref ->
                            ref.kind() == PlanningResourceKind.SOURCE &&
                            ref.ref().equals(panel.get("sourceRef"))
                    )
                    .findFirst();
                if (source.isEmpty()) return question(
                    plan,
                    AssistantMessages.SELECT_A_SOURCE_FROM_THE_CURRENT_DEVICE_CATALOG.text()
                );
                widget.put("sourceId", source.get().resourceId());
            }
            widgets.add(widget);
        }
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("name", values.get("name"));
        request.put("deviceIds", devices.stream().map(ResourceRef::resourceId).toList());
        // Per-widget intervals may differ. Do not collapse all periods in the conversation into one regex match.
        Object period = values.get("period");
        if (period != null && !(period instanceof String)) return question(
            plan,
            AssistantMessages.SPECIFY_THE_DASHBOARD_PERIOD.text()
        );
        request.put("period", period == null ? "LAST_24_HOURS" : period);
        request.put("widgets", widgets);
        JsonNode response;
        try {
            response = dashboards
                .post()
                .uri("/dashboards/composition/prepare")
                .header("Authorization", authorization)
                .body(request)
                .retrieve()
                .body(JsonNode.class);
        } catch (org.springframework.web.client.RestClientResponseException invalid) {
            var responseStatus = invalid.getStatusCode();
            int status = responseStatus.value();
            String category =
                responseStatus.isSameCodeAs(HttpStatus.UNAUTHORIZED) ||
                responseStatus.isSameCodeAs(HttpStatus.FORBIDDEN)
                    ? "ACCESS"
                    : responseStatus.isSameCodeAs(HttpStatus.NOT_FOUND)
                      ? "RESOURCE"
                      : responseStatus.is5xxServerError()
                        ? "DEPENDENCY"
                        : "INVALID_PLAN";
            throw new DashboardPreparationRejected(
                category,
                "COMPOSITION_HTTP_" + status,
                AssistantMessages.DOMAIN_PREPARATION_REJECTED_HTTP.text() +
                    status +
                    AssistantMessages.THE_PREVIOUS_VERSION_HAS_BEEN_PRESERVED.text(),
                responseStatus.isSameCodeAs(HttpStatus.BAD_REQUEST) ||
                    responseStatus.isSameCodeAs(HttpStatus.UNPROCESSABLE_CONTENT)
            );
        } catch (RestClientException invalid) {
            throw new DashboardPreparationRejected(
                "DEPENDENCY",
                "COMPOSITION_UNAVAILABLE",
                AssistantMessages.DOMAIN_PREPARATION_UNAVAILABLE_THE_PREVIOUS_VERSION_HAS_BEEN_PRESERVED.text(),
                false
            );
        }
        if (response == null || !"READY".equals(response.path("status").asText())) {
            String diagnostics =
                response == null
                    ? AssistantMessages.DASHBOARD_PREPARATION_UNAVAILABLE.text()
                    : java.util.stream.StreamSupport.stream(
                          response.path("diagnostics").spliterator(),
                          false
                      )
                          .map(JsonNode::asText)
                          .reduce((a, b) -> a + " " + b)
                          .orElse(AssistantMessages.SPECIFY_THE_DASHBOARD_WIDGETS.text());
            return question(plan, diagnostics);
        }
        var bindings = new ArrayList<Map<String, Object>>();
        for (JsonNode device : response.path("devices"))
            for (JsonNode source : device.path("sources")) {
                bindings.add(
                    Map.of(
                        "deviceId",
                        device.path("id").asText(),
                        SOURCE_ID,
                        source.path("id").asText(),
                        EXTERNAL_SOURCE_ID,
                        source.path("sourceId").asText()
                    )
                );
            }
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("compositionVersion", 1);
        parameters.put("prepareIntent", request);
        parameters.put("prepareDigest", response.path("digest").asText());
        parameters.put(
            "definition",
            mapper.convertValue(
                response.path("definition"),
                new TypeReference<Map<String, Object>>() {}
            )
        );
        parameters.put(
            "deviceNames",
            devices
                .stream()
                .map(ref -> ref.summary().get("name"))
                .toList()
        );
        parameters.put(SOURCE_BINDINGS, bindings);
        var action = new AgentAction(
            proposed.id(),
            proposed.tool(),
            AssistantMessages.CREATE_DASHBOARD.text() + values.get("name") + "»",
            AssistantMessages.REVIEW_THE_SELECTED_WIDGETS_LAYOUT_AND_DATA_A_PRIVATE.text(),
            true,
            parameters
        );
        return replace(
            plan,
            AssistantMessages.DASHBOARD_PREVIEW.text(),
            (context.context().containsKey("previousDashboardIntent")
                ? plan.explanation() +
                  AssistantMessages.REVIEW_THE_UPDATED_VERSION_PREVIOUS_VERSIONS_ARE_AVAILABLE_IN.text()
                : AssistantMessages.REVIEW_THE_WIDGETS_LAYOUT_AND_DATA_YOU_CAN_CHANGE.text()) +
                textHistoryNotice(widgets, context),
            List.of(action)
        );
    }

    /** External source IDs of the owner's definition by the catalogue IDs that callers select. */
    static Map<String, String> externalSources(Map<String, Object> reviewed) {
        var result = new LinkedHashMap<String, String>();
        if (reviewed.get(SOURCE_BINDINGS) instanceof List<?> bindings) for (Object item : bindings)
            if (
                item instanceof Map<?, ?> binding &&
                binding.get(SOURCE_ID) instanceof String id &&
                binding.get(EXTERNAL_SOURCE_ID) instanceof String external
            ) result.put(id, external);
        return result;
    }

    private String textHistoryNotice(List<Map<String, Object>> widgets, Prepared context) {
        boolean text = widgets.stream().anyMatch(
            widget ->
                "vehicle-timeline".equals(widget.get("type")) &&
                context
                    .refs()
                    .stream()
                    .anyMatch(
                        ref ->
                            ref.kind() == PlanningResourceKind.DASHBOARD_DATA &&
                            "string".equals(ref.summary().get("valueType")) &&
                            (ref.resourceId().equals(widget.get("dataChoiceId")) ||
                                (java.util.Objects.equals(
                                    ref.summary().get("key"),
                                    widget.get("vehicleField")
                                ) &&
                                    java.util.Objects.equals(
                                        ref.summary().get("sourceId"),
                                        widget.get("sourceId")
                                    ) &&
                                    widget.get("deviceIds") instanceof List<?> ids &&
                                    ids.equals(List.of(ref.summary().get("deviceId")))))
                    )
        );
        return text ? AssistantMessages.TEXT_VALUES_ARE_SHOWN_AS_A_LIST_A_NUMERIC.text() : "";
    }

    private List<ResourceRef> resolve(
        Prepared context,
        PlanningResourceKind kind,
        Object supplied
    ) {
        if (
            !(supplied instanceof List<?> refs) ||
            refs.isEmpty() ||
            refs.size() > DashboardCompositionLimits.MAX_DEVICES ||
            refs.stream().anyMatch(value -> !(value instanceof String)) ||
            Set.copyOf(refs).size() != refs.size()
        ) return null;
        List<ResourceRef> result = new ArrayList<>();
        for (Object value : refs) {
            var matching = context
                .refs()
                .stream()
                .filter(ref -> ref.kind() == kind && ref.ref().equals(value))
                .findFirst();
            if (matching.isEmpty()) return null;
            result.add(matching.get());
        }
        return result.stream().map(ResourceRef::resourceId).distinct().count() == result.size()
            ? result
            : null;
    }

    private AgentPlan question(AgentPlan plan, String message) {
        throw new DashboardPreparationRejected(message);
    }

    private AgentPlan replace(
        AgentPlan plan,
        String summary,
        String explanation,
        List<AgentAction> actions
    ) {
        return new AgentPlan(
            plan.id(),
            plan.userId(),
            plan.userMessage(),
            summary,
            explanation,
            plan.safetyNotes(),
            actions,
            plan.createdAt(),
            plan.providerType(),
            plan.providerName(),
            plan.modelId(),
            plan.providerId(),
            plan.modelConfigId(),
            plan.fallbackUsed()
        );
    }
}
