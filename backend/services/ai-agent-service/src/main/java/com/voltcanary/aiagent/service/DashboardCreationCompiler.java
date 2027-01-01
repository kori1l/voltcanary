package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.domain.DashboardCompositionLimits;
import com.voltcanary.aiagent.i18n.AssistantLanguage;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.json.StableOrder;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.model.PlanningQuestion;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Prepared;
import com.voltcanary.aiagent.settings.AiAgentProperties;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class DashboardCreationCompiler {

    private static final int SINGLE_RESOURCE_ACTION = 1;
    private static final int MAX_DASHBOARD_NAME_CHARACTERS =
        DashboardCompositionLimits.MAX_NAME_CHARACTERS;
    private static final Pattern UNSAFE = Pattern.compile(
        AssistantLanguage.PATTERN_DASHBOARD_UNSAFE_REQUEST.value()
    );
    private final ObjectMapper mapper;
    private final DashboardCompositionCompiler compositions;
    private final DashboardTemplateCompiler templates;

    public DashboardCreationCompiler(
        AiAgentProperties properties,
        RestClient.Builder builder,
        ObjectMapper mapper
    ) {
        this.mapper = mapper;
        this.compositions = new DashboardCompositionCompiler(properties, builder, mapper);
        this.templates = new DashboardTemplateCompiler(
            builder.clone().baseUrl(properties.getServices().getDashboardBaseUrl()).build(),
            mapper
        );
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
        if (!requested && creates.isEmpty()) {
            return plan;
        }
        AssistantMessages refusal = refusal(plan, creates);
        if (refusal != null) {
            return question(plan, refusal.text());
        }
        if (creates.isEmpty()) {
            return plan;
        }
        var proposed = creates.getFirst();
        var operations = operations(plan, context, proposed);
        if (operations != null) {
            proposed = proposed.withParameters(operations.intent());
        } else if (changesPreviousDashboard(context, proposed)) {
            if (!(context.context().get("previousDashboardIntent") instanceof Map<?, ?> previous)) {
                return question(
                    plan,
                    AssistantMessages.PREPARE_THE_INITIAL_DASHBOARD_VERSION_FIRST.text()
                );
            }
            plan = edited(plan, context, proposed, previous);
            proposed = plan.actions().getFirst();
        }
        proposed = withRememberedName(plan, context, proposed);
        if (proposed.parameters().containsKey("widgets")) {
            return composition(plan, context, proposed, operations, authorization);
        }
        if (context.context().containsKey("dashboardWidgetTypes")) {
            throw new DashboardPreparationRejected(
                "A dashboard composition requires name, deviceRefs and a nonempty widgets list. Do not return empty parameters or select legacy templates. Preserve all original requirements and the known name."
            );
        }
        return templates.compile(plan, context, proposed, authorization);
    }

    private static AssistantMessages refusal(AgentPlan plan, List<AgentAction> creates) {
        if (UNSAFE.matcher(plan.userMessage()).find()) {
            return AssistantMessages.ONE_PRIVATE_DRAFT_IS_SUPPORTED_WITHOUT_PUBLISHING_CHANGING_PERMISSIONS;
        }
        if (
            Pattern.compile(AssistantLanguage.PATTERN_MULTIPLE_DASHBOARDS.value())
                .matcher(plan.userMessage())
                .find()
        ) {
            return AssistantMessages.SELECT_ONE_DASHBOARD_EACH_DRAFT_IS_CONFIRMED_SEPARATELY;
        }
        if (creates.isEmpty()) {
            return plan.actions().isEmpty()
                ? null
                : AssistantMessages.SELECT_A_TEMPLATE_AND_PERSONAL_DEVICES_FOR_A_SEPARATE;
        }
        return creates.size() == SINGLE_RESOURCE_ACTION &&
            plan.actions().size() == SINGLE_RESOURCE_ACTION
            ? null
            : AssistantMessages.PREPARE_ONE_DASHBOARD_DEVICE_CREATION_IS_A_SEPARATE_CONFIRMED;
    }

    /** Null for a raw composition or template, which is accepted only without the operations protocol. */
    private DashboardOperationCompiler.Result operations(
        AgentPlan plan,
        Prepared context,
        AgentAction proposed
    ) {
        boolean enabled = DashboardOperationProtocol.VERSION.equals(
            context.context().get("dashboardPlanningProtocol")
        );
        if (!proposed.parameters().containsKey("protocol")) {
            if (enabled) {
                throw new DashboardPreparationRejected(
                    "Use only dashboard-operations-v1 operations; raw recomposition is not a fallback"
                );
            }
            return null;
        }
        if (!enabled) {
            throw new DashboardPreparationRejected(
                "Semantic operations are disabled for new planning"
            );
        }
        var operations = DashboardOperationCompiler.compile(
            DashboardOperationProtocol.parse(proposed.parameters(), mapper),
            context,
            String.valueOf(context.context().getOrDefault("dashboardTurnId", plan.id().toString()))
        );
        if (operations.restoreSteps() != null) {
            throw new DashboardPreparationRejected("Restore requires an authorized saved review");
        }
        return operations;
    }

    private static boolean changesPreviousDashboard(Prepared context, AgentAction proposed) {
        return (
            DashboardIntentEdits.incremental(proposed.parameters()) ||
            (context.context().containsKey("previousDashboardIntent") &&
                !proposed.parameters().containsKey("widgets") &&
                !proposed.parameters().containsKey("templateRef"))
        );
    }

    /** The plan explains the change; its only action holds the complete intent after the change. */
    private static AgentPlan edited(
        AgentPlan plan,
        Prepared context,
        AgentAction proposed,
        Map<?, ?> previous
    ) {
        try {
            var changed = DashboardIntentEdits.apply(proposed.parameters(), previous);
            if (
                context.context().containsKey("pendingDashboardChange") &&
                changed.equals(DashboardIntentEdits.apply(Map.of(), previous))
            ) {
                throw new DashboardPreparationRejected(
                    "The previous requested change is pending. Empty edits do not implement it; use a compatible widget/presentation for the original pending request."
                );
            }
            return plan.revised(
                plan.summary(),
                DashboardIntentEdits.describe(proposed.parameters(), previous),
                List.of(proposed.withParameters(changed))
            );
        } catch (IllegalArgumentException invalid) {
            throw new DashboardPreparationRejected(
                "Invalid incremental edit: " + invalid.getMessage()
            );
        }
    }

    private AgentAction withRememberedName(AgentPlan plan, Prepared context, AgentAction proposed) {
        if (
            !(context.context().get("name") instanceof String rememberedName) ||
            rememberedName.isBlank() ||
            (proposed.parameters().get("name") instanceof String text &&
                !text.isBlank() &&
                explicitName(plan.userMessage(), context, text))
        ) {
            return proposed;
        }
        var parameters = new LinkedHashMap<>(proposed.parameters());
        parameters.put("name", rememberedName);
        return proposed.withParameters(Map.copyOf(parameters));
    }

    private AgentPlan composition(
        AgentPlan plan,
        Prepared context,
        AgentAction proposed,
        DashboardOperationCompiler.Result operations,
        String authorization
    ) {
        Object name = proposed.parameters().get("name");
        if (
            !(name instanceof String text) ||
            !DashboardTaskName.confirmed(plan.userMessage(), context.context(), text)
        ) {
            return nameQuestion(plan, name);
        }
        if (
            operations == null &&
            proposed.parameters().get("widgets") instanceof List<?> panels &&
            panels.isEmpty()
        ) {
            return question(plan, AssistantMessages.SELECT_1_TO_12_WIDGETS.text());
        }
        var compiled = compositions.compile(plan, context, proposed, authorization);
        if (operations == null) {
            return compiled;
        }
        var action = compiled.actions().getFirst();
        var parameters = StableOrder.copy(action.parameters());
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
        return compiled.revised(
            compiled.summary(),
            compiled.explanation() + detail,
            List.of(action.withParameters(parameters))
        );
    }

    boolean explicitName(String message, Prepared context, String name) {
        return DashboardTaskName.grounded(message, context.context(), name);
    }

    static AgentPlan question(AgentPlan plan, String message) {
        return plan.revised(AssistantMessages.CLARIFICATION_REQUIRED.text(), message, List.of());
    }

    private static AgentPlan nameQuestion(AgentPlan plan, Object suggestedValue) {
        var result = question(plan, AssistantMessages.WHAT_SHOULD_THE_DASHBOARD_BE_CALLED.text());
        if (
            !(suggestedValue instanceof String value) ||
            value.isBlank() ||
            value.length() > MAX_DASHBOARD_NAME_CHARACTERS
        ) {
            return result;
        }
        String field = "name";
        return result.revised(
            result.summary(),
            result.explanation(),
            result.actions(),
            new PlanningQuestion(
                List.of(field),
                AssistantMessages.FOR_FIELD.text() +
                    field +
                    AssistantMessages.USE.text() +
                    value +
                    AssistantMessages.KEEP_OTHER_PARAMETERS_UNCHANGED.text(),
                value,
                Map.of(field, value)
            )
        );
    }
}
