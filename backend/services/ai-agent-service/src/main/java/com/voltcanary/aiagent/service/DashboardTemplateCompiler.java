package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.domain.DashboardCompositionLimits;
import com.voltcanary.aiagent.i18n.AssistantLanguage;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Prepared;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.ResourceRef;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Turns a selected catalogue template into one frozen dashboard draft. */
final class DashboardTemplateCompiler {

    private static final int UNIQUE_RESOURCE_MATCH = 1;
    private static final Set<String> FIELDS = Set.of(
        "name",
        "templateRef",
        "templateVersion",
        "deviceRefs",
        "sourceRefs",
        "metricRefs",
        "period",
        "panelLayout"
    );
    private static final Pattern RESOURCE_ID = Pattern.compile(
        "(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"
    );

    private record Intent(
        String name,
        String templateRef,
        int templateVersion,
        List<String> deviceRefs,
        List<String> sourceRefs,
        List<String> metricRefs,
        String period,
        List<Map<String, Object>> panelLayout
    ) {}

    private record Selection(
        ResourceRef template,
        List<ResourceRef> devices,
        List<ResourceRef> sources,
        List<ResourceRef> metrics
    ) {}

    private final RestClient dashboards;
    private final ObjectMapper mapper;

    DashboardTemplateCompiler(RestClient dashboards, ObjectMapper mapper) {
        this.dashboards = dashboards;
        this.mapper = mapper;
    }

    AgentPlan compile(
        AgentPlan plan,
        Prepared context,
        AgentAction proposed,
        String authorization
    ) {
        String message = plan.userMessage();
        // Legacy template commands cannot validate arbitrary metric/source preferences as a composition can.
        if (
            Pattern.compile(AssistantLanguage.PATTERN_UNSUPPORTED_TEMPLATE_REQUEST.value())
                .matcher(message)
                .find()
        ) {
            return question(
                plan,
                AssistantMessages.SPECIFY_A_SUPPORTED_TEMPLATE_METRICS_PERIOD_AND_SPECIFIC_PERSONAL
            );
        }
        if (!FIELDS.containsAll(proposed.parameters().keySet())) {
            return question(
                plan,
                AssistantMessages.ONLY_THE_NAME_TEMPLATE_PERIOD_AND_AVAILABLE_RESOURCE_REFERENCES
            );
        }
        Intent intent = intent(proposed);
        if (intent == null) {
            return question(
                plan,
                AssistantMessages.SPECIFY_THE_NAME_TEMPLATE_VERSION_AND_DEVICE_LIST
            );
        }
        if (!DashboardTaskName.confirmed(message, context.context(), intent.name())) {
            return question(
                plan,
                AssistantMessages.WHAT_SHOULD_THE_DASHBOARD_BE_CALLED_SUPPLY_A_QUOTED
            );
        }
        ResourceRef template = resolve(
            context.refs(),
            PlanningResourceKind.TEMPLATE,
            intent.templateRef()
        );
        if (
            template == null ||
            intent.templateVersion() != ((Number) template.summary().get("version")).intValue()
        ) {
            return question(
                plan,
                AssistantMessages.SELECT_AN_AVAILABLE_TEMPLATE_AND_ITS_CURRENT_CATALOG_VERSION
            );
        }
        if (requestsAnotherTemplate(message, context, template)) {
            return question(
                plan,
                AssistantMessages.THE_MODEL_SELECTED_A_DIFFERENT_TEMPLATE_SPECIFY_ONE_CATALOG
            );
        }
        var selection = selection(context, intent, template);
        if (selection == null) {
            return question(
                plan,
                AssistantMessages.SELECT_1_20_DISTINCT_PERSONAL_DEVICES_USING_CURRENT_CATALOG
            );
        }
        if (mentionsUnavailableResource(message, context)) {
            return question(
                plan,
                AssistantMessages.THE_SPECIFIED_RESOURCE_IS_UNAVAILABLE_SELECT_PERSONAL_RESOURCES_FROM
            );
        }
        String period;
        try {
            period = CreationPeriod.explicitOrProposed(
                message,
                intent.period(),
                context.context().get("clarificationAnswers") instanceof List<?> answers
                    ? answers
                    : List.of()
            );
        } catch (IllegalArgumentException ambiguous) {
            return question(plan, AssistantMessages.SELECT_ONE_RELATIVE_DASHBOARD_PERIOD);
        }
        Object panelLayout = panelLayout(intent, context, template);
        if (panelLayout != null && !validPanelLayout(panelLayout, template)) {
            return question(
                plan,
                AssistantMessages.SELECT_EXISTING_TEMPLATE_PANELS_FULL_HALF_THIRD_WIDTH_AND
            );
        }
        return prepare(
            plan,
            proposed,
            selection,
            request(intent, selection, period, panelLayout),
            authorization
        );
    }

    /** The owning service freezes the definition; the request keeps exactly the sources it chose. */
    private AgentPlan prepare(
        AgentPlan plan,
        AgentAction proposed,
        Selection selection,
        Map<String, Object> request,
        String authorization
    ) {
        JsonNode response;
        try {
            response = dashboards
                .post()
                .uri("/dashboard-templates/{id}/prepare", selection.template().resourceId())
                .header("Authorization", authorization)
                .body(request)
                .retrieve()
                .body(JsonNode.class);
        } catch (RestClientException rejected) {
            return question(
                plan,
                AssistantMessages.THE_TEMPLATE_OR_RESOURCES_ARE_UNAVAILABLE_CHECK_ACCESS_AND
            );
        }
        if (response == null) {
            return question(plan, AssistantMessages.TEMPLATE_PREPARATION_UNAVAILABLE);
        }
        if (!DashboardPreparationStatus.READY.isStatus(response.path("status").asText())) {
            return DashboardCreationCompiler.question(
                plan,
                StreamSupport.stream(response.path("diagnostics").spliterator(), false)
                    .map(JsonNode::asText)
                    .reduce((a, b) -> a + " " + b)
                    .orElse(AssistantMessages.SPECIFY_THE_TEMPLATE_AND_RESOURCES.text())
            );
        }
        List<String> frozenSources = new ArrayList<>();
        List<Map<String, Object>> sourceBindings = new ArrayList<>();
        for (JsonNode device : response.path("devices")) {
            for (JsonNode source : device.path("sourceIds")) {
                frozenSources.add(source.asText());
                sourceBindings.add(
                    Map.of("deviceId", device.path("id").asText(), "sourceId", source.asText())
                );
            }
        }
        if (
            !selection.sources().isEmpty() &&
            !new HashSet<>(frozenSources).equals(
                selection
                    .sources()
                    .stream()
                    .map(ResourceRef::resourceId)
                    .collect(Collectors.toSet())
            )
        ) {
            return question(
                plan,
                AssistantMessages.SELECT_ONE_UNAMBIGUOUS_SOURCE_FOR_EACH_DEVICE_THE_TEMPLATE
            );
        }
        request.put("sourceIds", frozenSources);
        return plan.revised(
            AssistantMessages.PRIVATE_DASHBOARD_DRAFT.text(),
            AssistantMessages.REVIEW_THE_TEMPLATE_DEVICES_PANELS_AND_PERIOD_PUBLICATION_AND.text(),
            List.of(review(proposed, selection, request, sourceBindings, response))
        );
    }

    private AgentAction review(
        AgentAction proposed,
        Selection selection,
        Map<String, Object> request,
        List<Map<String, Object>> sourceBindings,
        JsonNode response
    ) {
        var template = selection.template();
        var definition = response.path("definition");
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("templateId", template.resourceId());
        parameters.put("templateVersion", request.get("version"));
        parameters.put("templateName", template.summary().get("name"));
        parameters.put(
            "deviceNames",
            selection
                .devices()
                .stream()
                .map(ref -> ref.summary().get("name"))
                .toList()
        );
        parameters.put("sourceBindings", List.copyOf(sourceBindings));
        parameters.put("prepareIntent", Map.copyOf(request));
        parameters.put("prepareDigest", response.path("digest").asText());
        parameters.put(
            "definition",
            mapper.convertValue(definition, new TypeReference<Map<String, Object>>() {})
        );
        String devices = selection
            .devices()
            .stream()
            .map(ref -> ref.summary().get("name").toString())
            .collect(Collectors.joining(", "));
        String panels = StreamSupport.stream(definition.path("widgets").spliterator(), false)
            .map(widget -> widget.path("title").asText())
            .collect(Collectors.joining("; "));
        return new AgentAction(
            proposed.id(),
            AgentTool.CREATE_DASHBOARD,
            AssistantMessages.CREATE_PRIVATE_DRAFT.text().formatted(request.get("name")),
            AssistantMessages.TEMPLATE.text() +
                template.summary().get("name") +
                " v" +
                request.get("version") +
                AssistantMessages.DEVICES.text() +
                devices +
                AssistantMessages.PERIOD.text() +
                definition.path("defaultContext").path("time").path("preset").asText() +
                AssistantMessages.PANELS.text() +
                panels +
                AssistantMessages.DRAFT_ONLY_OPENS_THE_STANDARD_EDITOR.text(),
            true,
            Map.copyOf(parameters)
        );
    }

    /** Null when the proposed fields do not have the declared types. */
    private Intent intent(AgentAction proposed) {
        try {
            return mapper
                .readerFor(Intent.class)
                .without(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .readValue((JsonNode) mapper.valueToTree(proposed.parameters()));
        } catch (IOException | IllegalArgumentException invalid) {
            return null;
        }
    }

    private static Selection selection(Prepared context, Intent intent, ResourceRef template) {
        List<ResourceRef> devices = resolveAll(
            context,
            PlanningResourceKind.DEVICE,
            intent.deviceRefs(),
            DashboardCompositionLimits.MAX_DEVICES,
            true
        );
        List<ResourceRef> sources = resolveAll(
            context,
            PlanningResourceKind.SOURCE,
            intent.sourceRefs(),
            DashboardCompositionLimits.MAX_SOURCES,
            false
        );
        List<ResourceRef> metrics = resolveAll(
            context,
            PlanningResourceKind.METRIC,
            intent.metricRefs(),
            DashboardCompositionLimits.MAX_METRICS,
            false
        );
        return devices == null || sources == null || metrics == null
            ? null
            : new Selection(template, devices, sources, metrics);
    }

    private static Map<String, Object> request(
        Intent intent,
        Selection selection,
        String period,
        Object panelLayout
    ) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("version", intent.templateVersion());
        request.put("name", intent.name());
        request.put(
            "deviceIds",
            selection.devices().stream().map(ResourceRef::resourceId).toList()
        );
        if (period != null) {
            request.put("period", period);
        }
        request.put(
            "metricKeys",
            selection.metrics().stream().map(ResourceRef::resourceId).distinct().toList()
        );
        request.put(
            "sourceIds",
            selection.sources().stream().map(ResourceRef::resourceId).toList()
        );
        if (panelLayout != null) {
            request.put("panelLayout", panelLayout);
        }
        return request;
    }

    /** An edit without a layout keeps the one already reviewed for the same template. */
    private static Object panelLayout(Intent intent, Prepared context, ResourceRef template) {
        if (intent.panelLayout() != null) {
            return intent.panelLayout();
        }
        return context.context().get("previousDashboardIntent") instanceof Map<?, ?> previous &&
            template.ref().equals(previous.get("templateRef"))
            ? previous.get("panelLayout")
            : null;
    }

    private boolean validPanelLayout(Object value, ResourceRef template) {
        if (
            !(value instanceof List<?> panels) ||
            panels.isEmpty() ||
            panels.size() > DashboardCompositionLimits.MAX_WIDGETS
        ) {
            return false;
        }
        Set<String> keys = new HashSet<>();
        var available = mapper.valueToTree(template.summary().get("panels"));
        for (Object item : panels) {
            if (
                !(item instanceof Map<?, ?> panel) ||
                !Set.of("key", "width", "height").containsAll(panel.keySet())
            ) {
                return false;
            }
            if (
                !(panel.get("key") instanceof String key) ||
                !keys.add(key) ||
                StreamSupport.stream(available.spliterator(), false).noneMatch(candidate ->
                    key.equals(candidate.path("key").asText())
                )
            ) {
                return false;
            }
            if (
                panel.get("width") != null &&
                !Set.of("FULL", "HALF", "THIRD").contains(panel.get("width"))
            ) {
                return false;
            }
            Object height = panel.get("height");
            if (
                height != null &&
                (!(height instanceof Integer || height instanceof Long) ||
                    ((Number) height).longValue() < DashboardCompositionLimits.MIN_HEIGHT_ROWS ||
                    ((Number) height).longValue() > DashboardCompositionLimits.MAX_HEIGHT_ROWS)
            ) {
                return false;
            }
        }
        return true;
    }

    private static boolean requestsAnotherTemplate(
        String message,
        Prepared context,
        ResourceRef template
    ) {
        String request = latestTemplateRequest(message, context);
        return context
            .refs()
            .stream()
            .filter(
                candidate ->
                    candidate.kind() == PlanningResourceKind.TEMPLATE &&
                    !candidate.resourceId().equals(template.resourceId())
            )
            .anyMatch(candidate -> mentionsTemplate(request, candidate));
    }

    private static boolean mentionsUnavailableResource(String message, Prepared context) {
        return RESOURCE_ID.matcher(message)
            .results()
            .anyMatch(mention ->
                context
                    .refs()
                    .stream()
                    .noneMatch(ref -> ref.resourceId().equalsIgnoreCase(mention.group()))
            );
    }

    private static String latestTemplateRequest(String message, Prepared context) {
        if (context.context().get("clarificationAnswers") instanceof List<?> answers) {
            for (int index = answers.size() - 1; index >= 0; index--) {
                if (answers.get(index) instanceof String answer) {
                    boolean ordinal = Pattern.compile(
                        AssistantLanguage.PATTERN_TEMPLATE_ORDINAL.value()
                    )
                        .matcher(answer)
                        .find();
                    if (
                        ordinal ||
                        context
                            .refs()
                            .stream()
                            .filter(ref -> ref.kind() == PlanningResourceKind.TEMPLATE)
                            .anyMatch(ref -> mentionsTemplate(answer, ref))
                    ) {
                        return answer;
                    }
                }
            }
        }
        return message;
    }

    private static boolean mentionsTemplate(String message, ResourceRef template) {
        String label = String.valueOf(template.summary().get("name"));
        String prefix = AssistantLanguage.PATTERN_TEMPLATE_PREFIX.value();
        return Pattern.compile(
            prefix +
                "(?:" +
                Pattern.quote(label) +
                "|" +
                Pattern.quote(template.resourceId()) +
                ")(?![\\p{L}\\p{N}_-])"
        )
            .matcher(message)
            .find();
    }

    private static List<ResourceRef> resolveAll(
        Prepared context,
        PlanningResourceKind kind,
        Collection<String> values,
        int maximum,
        boolean required
    ) {
        if (values == null || values.isEmpty()) {
            return required ? null : List.of();
        }
        if (values.size() > maximum || values.stream().distinct().count() != values.size()) {
            return null;
        }
        List<ResourceRef> result = new ArrayList<>();
        for (String value : values) {
            var ref = resolve(context.refs(), kind, value);
            if (ref == null) {
                return null;
            }
            result.add(ref);
        }
        if (result.stream().map(ResourceRef::resourceId).distinct().count() != result.size()) {
            return null;
        }
        return result;
    }

    private static ResourceRef resolve(
        List<ResourceRef> refs,
        PlanningResourceKind kind,
        String value
    ) {
        if (value == null) {
            return null;
        }
        var matches = refs
            .stream()
            .filter(
                ref ->
                    ref.kind() == kind &&
                    (ref.ref().equals(value) ||
                        ref.resourceId().equals(value) ||
                        value.equalsIgnoreCase(String.valueOf(ref.summary().get("name"))))
            )
            .toList();
        return matches.stream().map(ResourceRef::resourceId).distinct().count() ==
            UNIQUE_RESOURCE_MATCH
            ? matches.getFirst()
            : null;
    }

    private static AgentPlan question(AgentPlan plan, AssistantMessages message) {
        return DashboardCreationCompiler.question(plan, message.text());
    }
}
