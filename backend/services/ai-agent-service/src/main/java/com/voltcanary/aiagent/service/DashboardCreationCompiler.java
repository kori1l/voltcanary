package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.config.AiAgentProperties;
import com.voltcanary.aiagent.domain.DashboardCompositionLimits;
import com.voltcanary.aiagent.i18n.AssistantLanguage;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Prepared;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.ResourceRef;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class DashboardCreationCompiler {

    private static final int SINGLE_RESOURCE_ACTION = 1;
    private static final int UNIQUE_RESOURCE_MATCH = 1;
    private static final int MAX_DASHBOARD_NAME_CHARACTERS =
        DashboardCompositionLimits.MAX_NAME_CHARACTERS;
    private static final int MAX_SELECTED_DEVICES = DashboardCompositionLimits.MAX_DEVICES;
    private static final int MAX_SELECTED_SOURCES = DashboardCompositionLimits.MAX_SOURCES;
    private static final int MAX_SELECTED_METRICS = DashboardCompositionLimits.MAX_METRICS;
    private static final int MAX_LAYOUT_PANELS = DashboardCompositionLimits.MAX_WIDGETS;
    private static final int MIN_PANEL_HEIGHT = DashboardCompositionLimits.MIN_HEIGHT_ROWS;
    private static final int MAX_PANEL_HEIGHT = DashboardCompositionLimits.MAX_HEIGHT_ROWS;

    public record CreateDashboardIntent(
        String name,
        String templateRef,
        int templateVersion,
        List<String> deviceRefs,
        List<String> sourceRefs,
        List<String> metricRefs,
        String period,
        List<Map<String, Object>> panelLayout
    ) {}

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
    private static final Pattern UNSAFE = Pattern.compile(
        AssistantLanguage.PATTERN_DASHBOARD_UNSAFE_REQUEST.value()
    );
    private final RestClient dashboards;
    private final ObjectMapper mapper;
    private final DashboardCompositionCompiler compositions;

    public DashboardCreationCompiler(
        AiAgentProperties properties,
        RestClient.Builder builder,
        ObjectMapper mapper
    ) {
        dashboards = builder
            .clone()
            .baseUrl(properties.getServices().getDashboardBaseUrl())
            .build();
        this.mapper = mapper;
        this.compositions = new DashboardCompositionCompiler(properties, builder, mapper);
    }

    public AgentPlan compile(
        AgentPlan plan,
        Prepared context,
        boolean requested,
        String authorization
    ) {
        var creates = plan
            .actions()
            .stream()
            .filter(action -> action.tool() == AgentTool.CREATE_DASHBOARD)
            .toList();
        if (!requested && creates.isEmpty()) return plan;
        if (UNSAFE.matcher(plan.userMessage()).find()) return question(
            plan,
            AssistantMessages.ONE_PRIVATE_DRAFT_IS_SUPPORTED_WITHOUT_PUBLISHING_CHANGING_PERMISSIONS.text()
        );
        if (
            Pattern.compile(AssistantLanguage.PATTERN_MULTIPLE_DASHBOARDS.value())
                .matcher(plan.userMessage())
                .find()
        ) return question(
            plan,
            AssistantMessages.SELECT_ONE_DASHBOARD_EACH_DRAFT_IS_CONFIRMED_SEPARATELY.text()
        );
        if (creates.isEmpty()) return plan.actions().isEmpty()
            ? plan
            : question(
                  plan,
                  AssistantMessages.SELECT_A_TEMPLATE_AND_PERSONAL_DEVICES_FOR_A_SEPARATE.text()
              );
        if (
            creates.size() != SINGLE_RESOURCE_ACTION ||
            plan.actions().size() != SINGLE_RESOURCE_ACTION
        ) return question(
            plan,
            AssistantMessages.PREPARE_ONE_DASHBOARD_DEVICE_CREATION_IS_A_SEPARATE_CONFIRMED.text()
        );
        var proposed = creates.getFirst();
        DashboardOperationCompiler.Result operations = null;
        if (proposed.parameters().containsKey("protocol")) {
            if (
                !DashboardOperationProtocol.VERSION.equals(
                    context.context().get("dashboardPlanningProtocol")
                )
            ) throw new DashboardPreparationRejected(
                "Semantic operations are disabled for new planning"
            );
            operations = DashboardOperationCompiler.compile(
                DashboardOperationProtocol.parse(proposed.parameters(), mapper),
                context,
                String.valueOf(
                    context.context().getOrDefault("dashboardTurnId", plan.id().toString())
                )
            );
            if (operations.restoreSteps() != null) throw new DashboardPreparationRejected(
                "Restore requires an authorized saved review"
            );
            proposed = new AgentAction(
                proposed.id(),
                proposed.tool(),
                proposed.title(),
                proposed.description(),
                proposed.requiresConfirmation(),
                operations.intent()
            );
        } else if (
            DashboardOperationProtocol.VERSION.equals(
                context.context().get("dashboardPlanningProtocol")
            )
        ) {
            throw new DashboardPreparationRejected(
                "Use only dashboard-operations-v1 operations; raw recomposition is not a fallback"
            );
        }
        if (
            operations == null &&
            (DashboardIntentEdits.incremental(proposed.parameters()) ||
                (context.context().containsKey("previousDashboardIntent") &&
                    !proposed.parameters().containsKey("widgets") &&
                    !proposed.parameters().containsKey("templateRef")))
        ) {
            if (!(context.context().get("previousDashboardIntent") instanceof Map<?, ?> previous)) {
                return question(
                    plan,
                    AssistantMessages.PREPARE_THE_INITIAL_DASHBOARD_VERSION_FIRST.text()
                );
            }
            try {
                if (
                    context.context().containsKey("pendingDashboardChange") &&
                    DashboardIntentEdits.apply(proposed.parameters(), previous).equals(
                        DashboardIntentEdits.apply(Map.of(), previous)
                    )
                ) {
                    throw new DashboardPreparationRejected(
                        "The previous requested change is pending. Empty edits do not implement it; use a compatible widget/presentation for the original pending request."
                    );
                }
                plan = replace(
                    plan,
                    plan.summary(),
                    DashboardIntentEdits.describe(proposed.parameters(), previous),
                    plan.actions()
                );
                proposed = new AgentAction(
                    proposed.id(),
                    proposed.tool(),
                    proposed.title(),
                    proposed.description(),
                    proposed.requiresConfirmation(),
                    DashboardIntentEdits.apply(proposed.parameters(), previous)
                );
            } catch (IllegalArgumentException invalid) {
                throw new DashboardPreparationRejected(
                    "Invalid incremental edit: " + invalid.getMessage()
                );
            }
        }
        if (
            context.context().get("name") instanceof String rememberedName &&
            !rememberedName.isBlank()
        ) {
            Object candidate = proposed.parameters().get("name");
            if (
                !(candidate instanceof String text) ||
                text.isBlank() ||
                !explicitName(plan.userMessage(), context, text)
            ) {
                var parameters = new LinkedHashMap<>(proposed.parameters());
                parameters.put("name", rememberedName);
                proposed = new AgentAction(
                    proposed.id(),
                    proposed.tool(),
                    proposed.title(),
                    proposed.description(),
                    proposed.requiresConfirmation(),
                    Map.copyOf(parameters)
                );
            }
        }
        if (proposed.parameters().containsKey("widgets")) {
            Object name = proposed.parameters().get("name");
            if (
                !(name instanceof String text) ||
                text.isBlank() ||
                text.length() > MAX_DASHBOARD_NAME_CHARACTERS ||
                !explicitName(plan.userMessage(), context, text)
            ) {
                return question(
                    plan,
                    AssistantMessages.WHAT_SHOULD_THE_DASHBOARD_BE_CALLED.text(),
                    "name",
                    name
                );
            }
            if (
                operations == null &&
                proposed.parameters().get("widgets") instanceof List<?> panels &&
                panels.isEmpty()
            ) return question(plan, AssistantMessages.SELECT_1_TO_12_WIDGETS.text());
            var compiled = compositions.compile(plan, context, proposed, authorization);
            if (operations == null) return compiled;
            var action = compiled.actions().getFirst();
            var parameters = new LinkedHashMap<>(action.parameters());
            parameters.put("planningProtocol", DashboardOperationProtocol.VERSION);
            parameters.put("operationChanges", operations.allowedChanges());
            parameters.put("expectedOutcomes", operations.expectedOutcomes());
            parameters.put("responsiveReflow", operations.responsiveReflow());
            parameters.put(
                "pendingChangeIds",
                context.context().getOrDefault("pendingDashboardChangeIds", List.of())
            );
            String detail = operations.responsiveReflow()
                ? AssistantMessages.SIZES_WERE_ROUNDED_TO_GRID_ROWS_ADJACENT_PANELS_MAY.text()
                : "";
            return replace(
                compiled,
                compiled.summary(),
                compiled.explanation() + detail,
                List.of(
                    new AgentAction(
                        action.id(),
                        action.tool(),
                        action.title(),
                        action.description(),
                        action.requiresConfirmation(),
                        parameters
                    )
                )
            );
        }
        if (context.context().containsKey("dashboardWidgetTypes")) {
            throw new DashboardPreparationRejected(
                "A dashboard composition requires name, deviceRefs and a nonempty widgets list. Do not return empty parameters or select legacy templates. Preserve all original requirements and the known name."
            );
        }
        // Legacy template commands cannot validate arbitrary metric/source preferences as a composition can.
        if (
            Pattern.compile(AssistantLanguage.PATTERN_UNSUPPORTED_TEMPLATE_REQUEST.value())
                .matcher(plan.userMessage())
                .find()
        ) {
            return question(
                plan,
                AssistantMessages.SPECIFY_A_SUPPORTED_TEMPLATE_METRICS_PERIOD_AND_SPECIFIC_PERSONAL.text()
            );
        }
        if (!FIELDS.containsAll(proposed.parameters().keySet())) return question(
            plan,
            AssistantMessages.ONLY_THE_NAME_TEMPLATE_PERIOD_AND_AVAILABLE_RESOURCE_REFERENCES.text()
        );
        CreateDashboardIntent intent;
        try {
            intent = mapper
                .readerFor(CreateDashboardIntent.class)
                .without(com.fasterxml.jackson.databind.DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .with(
                    com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES
                )
                .readValue((JsonNode) mapper.valueToTree(proposed.parameters()));
        } catch (java.io.IOException | IllegalArgumentException invalid) {
            return question(
                plan,
                AssistantMessages.SPECIFY_THE_NAME_TEMPLATE_VERSION_AND_DEVICE_LIST.text()
            );
        }
        if (
            intent.name() == null ||
            intent.name().isBlank() ||
            intent.name().length() > MAX_DASHBOARD_NAME_CHARACTERS ||
            !explicitName(plan.userMessage(), context, intent.name())
        ) return question(
            plan,
            AssistantMessages.WHAT_SHOULD_THE_DASHBOARD_BE_CALLED_SUPPLY_A_QUOTED.text()
        );
        ResourceRef template = resolve(
            context.refs(),
            PlanningResourceKind.TEMPLATE,
            intent.templateRef()
        );
        if (
            template == null ||
            intent.templateVersion() != ((Number) template.summary().get("version")).intValue()
        ) return question(
            plan,
            AssistantMessages.SELECT_AN_AVAILABLE_TEMPLATE_AND_ITS_CURRENT_CATALOG_VERSION.text()
        );
        String templateRequest = latestTemplateRequest(plan.userMessage(), context);
        for (ResourceRef candidate : context.refs())
            if (
                candidate.kind() == PlanningResourceKind.TEMPLATE &&
                !candidate.resourceId().equals(template.resourceId())
            ) {
                if (mentionsTemplate(templateRequest, candidate)) {
                    return question(
                        plan,
                        AssistantMessages.THE_MODEL_SELECTED_A_DIFFERENT_TEMPLATE_SPECIFY_ONE_CATALOG.text()
                    );
                }
            }
        List<ResourceRef> devices = resolveAll(
            context,
            PlanningResourceKind.DEVICE,
            intent.deviceRefs(),
            MAX_SELECTED_DEVICES,
            true
        );
        List<ResourceRef> sources = resolveAll(
            context,
            PlanningResourceKind.SOURCE,
            intent.sourceRefs(),
            MAX_SELECTED_SOURCES,
            false
        );
        List<ResourceRef> metrics = resolveAll(
            context,
            PlanningResourceKind.METRIC,
            intent.metricRefs(),
            MAX_SELECTED_METRICS,
            false
        );
        if (devices == null || sources == null || metrics == null) return question(
            plan,
            AssistantMessages.SELECT_1_20_DISTINCT_PERSONAL_DEVICES_USING_CURRENT_CATALOG.text()
        );
        var mentionedIds = Pattern.compile(
            "(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"
        ).matcher(plan.userMessage());
        while (mentionedIds.find()) {
            String id = mentionedIds.group();
            if (
                context
                    .refs()
                    .stream()
                    .noneMatch(ref -> ref.resourceId().equalsIgnoreCase(id))
            ) return question(
                plan,
                AssistantMessages.THE_SPECIFIED_RESOURCE_IS_UNAVAILABLE_SELECT_PERSONAL_RESOURCES_FROM.text()
            );
        }
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("version", intent.templateVersion());
        request.put("name", intent.name());
        request.put("deviceIds", devices.stream().map(ResourceRef::resourceId).toList());
        try {
            var answers =
                context.context().get("clarificationAnswers") instanceof List<?> values
                    ? values
                    : List.of();
            String period = CreationPeriod.explicitOrProposed(
                plan.userMessage(),
                intent.period(),
                answers
            );
            if (period != null) request.put("period", period);
        } catch (IllegalArgumentException ambiguous) {
            return question(plan, AssistantMessages.SELECT_ONE_RELATIVE_DASHBOARD_PERIOD.text());
        }
        request.put(
            "metricKeys",
            metrics.stream().map(ResourceRef::resourceId).distinct().toList()
        );
        request.put("sourceIds", sources.stream().map(ResourceRef::resourceId).toList());
        Object panelLayout = intent.panelLayout();
        if (
            panelLayout == null &&
            context.context().get("previousDashboardIntent") instanceof Map<?, ?> previous &&
            template.ref().equals(previous.get("templateRef"))
        ) panelLayout = previous.get("panelLayout");
        if (panelLayout != null) {
            if (!validPanelLayout(panelLayout, template)) return question(
                plan,
                AssistantMessages.SELECT_EXISTING_TEMPLATE_PANELS_FULL_HALF_THIRD_WIDTH_AND.text()
            );
            request.put("panelLayout", panelLayout);
        }
        JsonNode response;
        try {
            response = dashboards
                .post()
                .uri("/dashboard-templates/{id}/prepare", template.resourceId())
                .header("Authorization", authorization)
                .body(request)
                .retrieve()
                .body(JsonNode.class);
        } catch (RestClientException rejected) {
            return question(
                plan,
                AssistantMessages.THE_TEMPLATE_OR_RESOURCES_ARE_UNAVAILABLE_CHECK_ACCESS_AND.text()
            );
        }
        if (response == null || !"READY".equals(response.path("status").asText())) {
            String diagnostics =
                response == null
                    ? AssistantMessages.TEMPLATE_PREPARATION_UNAVAILABLE.text()
                    : java.util.stream.StreamSupport.stream(
                          response.path("diagnostics").spliterator(),
                          false
                      )
                          .map(JsonNode::asText)
                          .reduce((a, b) -> a + " " + b)
                          .orElse(AssistantMessages.SPECIFY_THE_TEMPLATE_AND_RESOURCES.text());
            return question(plan, diagnostics);
        }
        List<String> frozenSources = new ArrayList<>();
        List<Map<String, Object>> sourceBindings = new ArrayList<>();
        for (JsonNode device : response.path("devices"))
            for (JsonNode source : device.path("sourceIds")) {
                frozenSources.add(source.asText());
                sourceBindings.add(
                    Map.of("deviceId", device.path("id").asText(), "sourceId", source.asText())
                );
            }
        if (
            !sources.isEmpty() &&
            !new java.util.HashSet<>(frozenSources).equals(
                sources
                    .stream()
                    .map(ResourceRef::resourceId)
                    .collect(java.util.stream.Collectors.toSet())
            )
        ) {
            return question(
                plan,
                AssistantMessages.SELECT_ONE_UNAMBIGUOUS_SOURCE_FOR_EACH_DEVICE_THE_TEMPLATE.text()
            );
        }
        request.put("sourceIds", frozenSources);
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("templateId", template.resourceId());
        parameters.put("templateVersion", intent.templateVersion());
        parameters.put("templateName", template.summary().get("name"));
        parameters.put(
            "deviceNames",
            devices
                .stream()
                .map(ref -> ref.summary().get("name"))
                .toList()
        );
        parameters.put("sourceBindings", List.copyOf(sourceBindings));
        parameters.put("prepareIntent", Map.copyOf(request));
        parameters.put("prepareDigest", response.path("digest").asText());
        parameters.put(
            "definition",
            mapper.convertValue(
                response.path("definition"),
                new TypeReference<Map<String, Object>>() {}
            )
        );
        String panels = java.util.stream.StreamSupport.stream(
            response.path("definition").path("widgets").spliterator(),
            false
        )
            .map(widget -> widget.path("title").asText())
            .reduce((a, b) -> a + "; " + b)
            .orElse("");
        var compiled = new AgentAction(
            proposed.id(),
            AgentTool.CREATE_DASHBOARD,
            AssistantMessages.CREATE_PRIVATE_DRAFT.text() + intent.name() + "»",
            AssistantMessages.TEMPLATE.text() +
                template.summary().get("name") +
                " v" +
                intent.templateVersion() +
                AssistantMessages.DEVICES.text() +
                devices
                    .stream()
                    .map(ref -> ref.summary().get("name").toString())
                    .reduce((a, b) -> a + ", " + b)
                    .orElse("") +
                AssistantMessages.PERIOD.text() +
                response
                    .path("definition")
                    .path("defaultContext")
                    .path("time")
                    .path("preset")
                    .asText() +
                AssistantMessages.PANELS.text() +
                panels +
                AssistantMessages.DRAFT_ONLY_OPENS_THE_STANDARD_EDITOR.text(),
            true,
            Map.copyOf(parameters)
        );
        return replace(
            plan,
            AssistantMessages.PRIVATE_DASHBOARD_DRAFT.text(),
            AssistantMessages.REVIEW_THE_TEMPLATE_DEVICES_PANELS_AND_PERIOD_PUBLICATION_AND.text(),
            List.of(compiled)
        );
    }

    boolean explicitName(String message, Prepared context, String name) {
        String supplied = DashboardTaskName.explicit(message, context.context());
        if (supplied != null) return supplied.equals(name);
        if (name.equals(context.context().get("name"))) return true;
        if (
            context.context().get("priorSuggestedValues") instanceof Map<?, ?> suggestions &&
            name.equals(suggestions.get("name"))
        ) return true;
        if (
            context.context().get("clarificationAnswers") instanceof List<?> answers &&
            answers.contains(name)
        ) return true;
        String folded = message.toLowerCase(java.util.Locale.ROOT),
            value = name.toLowerCase(java.util.Locale.ROOT);
        return (
            folded.contains("«" + value + "»") ||
            folded.contains("\"" + value + "\"") ||
            Pattern.compile(AssistantLanguage.PATTERN_NAMING_PREFIX.value() + Pattern.quote(name))
                .matcher(message)
                .find()
        );
    }

    private boolean validPanelLayout(Object value, ResourceRef template) {
        if (
            !(value instanceof List<?> panels) ||
            panels.isEmpty() ||
            panels.size() > MAX_LAYOUT_PANELS
        ) return false;
        Set<String> keys = new java.util.HashSet<>();
        var available = mapper.valueToTree(template.summary().get("panels"));
        for (Object item : panels) {
            if (
                !(item instanceof Map<?, ?> panel) ||
                !Set.of("key", "width", "height").containsAll(panel.keySet())
            ) return false;
            if (
                !(panel.get("key") instanceof String key) ||
                !keys.add(key) ||
                java.util.stream.StreamSupport.stream(available.spliterator(), false).noneMatch(
                    candidate -> key.equals(candidate.path("key").asText())
                )
            ) return false;
            if (
                panel.get("width") != null &&
                !Set.of("FULL", "HALF", "THIRD").contains(panel.get("width"))
            ) return false;
            Object height = panel.get("height");
            if (
                height != null &&
                (!(height instanceof Integer || height instanceof Long) ||
                    ((Number) height).longValue() < MIN_PANEL_HEIGHT ||
                    ((Number) height).longValue() > MAX_PANEL_HEIGHT)
            ) return false;
        }
        return true;
    }

    private String latestTemplateRequest(String message, Prepared context) {
        if (context.context().get("clarificationAnswers") instanceof List<?> answers) {
            for (int index = answers.size() - 1; index >= 0; index--) if (
                answers.get(index) instanceof String answer
            ) {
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
                ) return answer;
            }
        }
        return message;
    }

    private boolean mentionsTemplate(String message, ResourceRef template) {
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

    private List<ResourceRef> resolveAll(
        Prepared context,
        PlanningResourceKind kind,
        Collection<String> values,
        int maximum,
        boolean required
    ) {
        if (values == null || values.isEmpty()) return required ? null : List.of();
        if (
            values.size() > maximum || values.stream().distinct().count() != values.size()
        ) return null;
        List<ResourceRef> result = new ArrayList<>();
        for (String value : values) {
            var ref = resolve(context.refs(), kind, value);
            if (ref == null) return null;
            result.add(ref);
        }
        if (
            result.stream().map(ResourceRef::resourceId).distinct().count() != result.size()
        ) return null;
        return result;
    }

    private ResourceRef resolve(List<ResourceRef> refs, PlanningResourceKind kind, String value) {
        if (value == null) return null;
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

    private AgentPlan question(AgentPlan plan, String message) {
        return replace(plan, AssistantMessages.CLARIFICATION_REQUIRED.text(), message, List.of());
    }

    private AgentPlan question(
        AgentPlan plan,
        String message,
        String field,
        Object suggestedValue
    ) {
        var result = question(plan, message);
        if (
            !(suggestedValue instanceof String value) ||
            value.isBlank() ||
            value.length() > MAX_DASHBOARD_NAME_CHARACTERS
        ) return result;
        var suggestion = new com.voltcanary.aiagent.model.PlanningQuestion(
            List.of(field),
            AssistantMessages.FOR_FIELD.text() +
                field +
                AssistantMessages.USE.text() +
                value +
                AssistantMessages.KEEP_OTHER_PARAMETERS_UNCHANGED.text(),
            value,
            Map.of(field, value)
        );
        return new AgentPlan(
            result.id(),
            result.userId(),
            result.userMessage(),
            result.summary(),
            result.explanation(),
            result.safetyNotes(),
            result.actions(),
            result.createdAt(),
            result.providerType(),
            result.providerName(),
            result.modelId(),
            result.providerId(),
            result.modelConfigId(),
            result.fallbackUsed(),
            suggestion
        );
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
