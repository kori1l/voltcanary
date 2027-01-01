package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.domain.AiAgentFailure;
import com.voltcanary.aiagent.json.StableOrder;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.port.TraceStatus;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.ResourceRef;
import com.voltcanary.aiagent.trace.AssistantTrace;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import org.springframework.stereotype.Component;

@Component
public class CreationTaskPlanning {

    private static final int MAX_PLAN_ACTIONS = 12;

    public record PreparedTask(AgentPlan plan, AuthorizedPlanningContext.Prepared context) {}

    private final AuthorizedPlanningContext contexts;
    private final DashboardPlanningContext dashboardContext;
    private final DeviceCreationCompiler devices;
    private final PlanningInputGuard guard;
    private final CreationDrafts drafts;

    public CreationTaskPlanning(
        ActionPlanner planner,
        AuthorizedPlanningContext contexts,
        DashboardPlanningContext dashboardContext,
        DeviceCreationCompiler devices,
        DashboardCreationCompiler dashboards,
        PlanningInputGuard guard,
        ObjectMapper mapper
    ) {
        this.contexts = contexts;
        this.dashboardContext = dashboardContext;
        this.devices = devices;
        this.guard = guard;
        this.drafts = new CreationDrafts(planner, dashboards, mapper);
    }

    public PreparedTask prepare(
        AuthenticatedUser user,
        String message,
        Map<String, Object> input,
        UUID providerId,
        UUID modelId,
        String authorization
    ) {
        return prepare(user, message, input, providerId, modelId, authorization, null);
    }

    public PreparedTask prepare(
        AuthenticatedUser user,
        String message,
        Map<String, Object> input,
        UUID providerId,
        UUID modelId,
        String authorization,
        Function<AgentPlan, PreparedTask> restore
    ) {
        return prepare(
            user,
            message,
            input,
            providerId,
            modelId,
            authorization,
            restore,
            name -> {}
        );
    }

    public PreparedTask prepare(
        AuthenticatedUser user,
        String message,
        Map<String, Object> input,
        UUID providerId,
        UUID modelId,
        String authorization,
        Function<AgentPlan, PreparedTask> restore,
        Consumer<String> confirmedName
    ) {
        boolean dashboard = dashboard(message, input);
        var values = values(message, input, dashboard);
        AssistantTrace.event(
            "CONTEXT",
            TraceStatus.STARTED,
            null,
            Map.of(
                "inputFields",
                values.keySet(),
                "selectedDeviceId",
                String.valueOf(values.get("deviceId")),
                "dashboard",
                dashboard
            )
        );
        var draft = drafts.prepare(
            new CreationDrafts.Request(
                user,
                message,
                input,
                providerId,
                modelId,
                authorization,
                dashboard,
                restore,
                confirmedName
            ),
            context(user, message, values, authorization, dashboard)
        );
        if (draft.savedReview() != null) {
            return draft.savedReview();
        }
        var context = draft.context();
        var plan = dashboard
            ? DashboardSourceChoiceRequired.availableOptions(draft.plan(), context)
            : compiledDevice(draft.plan(), context);
        plan = withDuplicateNameReview(plan, authorization);
        if (plan.actions().size() > MAX_PLAN_ACTIONS) {
            throw AiAgentFailure.PLAN_TOO_LARGE.because(
                "At most " + MAX_PLAN_ACTIONS + " actions per plan"
            );
        }
        for (var action : plan.actions()) {
            guard.inspect(action.parameters());
        }
        AssistantTrace.event(
            "VALIDATION",
            TraceStatus.SUCCEEDED,
            null,
            Map.of("reviewId", plan.id(), "actionCount", plan.actions().size())
        );
        return new PreparedTask(
            plan,
            new AuthorizedPlanningContext.Prepared(
                context.scope(),
                context.context(),
                plan.actions().isEmpty()
                    ? withoutDescriptors(context.refs())
                    : usedReferences(plan, context.refs())
            )
        );
    }

    private boolean dashboard(String message, Map<String, Object> input) {
        if (PlanningTaskKind.DASHBOARD.selected(input)) {
            return true;
        }
        boolean device =
            (input != null && input.containsKey("originalDeviceRequest")) ||
            DeviceTaskContext.requested(message);
        return !device && dashboardContext.requested(message);
    }

    private static Map<String, Object> values(
        String message,
        Map<String, Object> input,
        boolean dashboard
    ) {
        var values = StableOrder.<String, Object>copy(input == null ? Map.of() : input);
        if (!dashboard) {
            return StableOrder.copy(DeviceTaskContext.prepare(message, values));
        }
        values.putIfAbsent("originalDashboardRequest", message);
        String explicitName = DashboardTaskName.explicit(message, values);
        if (explicitName != null) {
            values.put("name", explicitName);
        }
        return values;
    }

    private AuthorizedPlanningContext.Prepared context(
        AuthenticatedUser user,
        String message,
        Map<String, Object> values,
        String authorization,
        boolean dashboard
    ) {
        var context = contexts.prepare(user, authorization, message, values);
        if (!dashboard) {
            return context;
        }
        try (var capabilities = AssistantTrace.start("CAPABILITIES", Map.of())) {
            context = dashboardContext.enrich(context, values, authorization);
            capabilities.success(Map.of());
        }
        return context;
    }

    private AgentPlan compiledDevice(AgentPlan plan, AuthorizedPlanningContext.Prepared context) {
        try (
            var compilation = AssistantTrace.start(
                "DEVICE_COMPILATION",
                Map.of("candidateActions", plan.actions())
            )
        ) {
            var compiled = devices.compile(plan, context);
            compilation.success(Map.of("reviewId", compiled.id(), "actions", compiled.actions()));
            return compiled;
        }
    }

    private AgentPlan withDuplicateNameReview(AgentPlan plan, String authorization) {
        if (
            plan.actions().size() != 1 ||
            plan.actions().getFirst().tool() != AgentTool.CREATE_DEVICE
        ) {
            return plan;
        }
        String name = plan.actions().getFirst().parameters().get("name").toString();
        return devices.duplicateReview(plan, contexts.hasDeviceName(name, authorization));
    }

    /** Only resources used by the review keep their references; frozen sources get a current one. */
    private static List<ResourceRef> usedReferences(AgentPlan plan, List<ResourceRef> offered) {
        var refs = new ArrayList<>(offered);
        for (var action : plan.actions()) {
            if (
                action.tool() == AgentTool.CREATE_DASHBOARD &&
                action.parameters().get("sourceBindings") instanceof Collection<?> bindings
            ) {
                for (var item : bindings) {
                    if (item instanceof Map<?, ?> binding) {
                        addSource(refs, binding);
                    }
                }
            }
        }
        var mentioned = new HashSet<String>();
        for (var action : plan.actions()) {
            collect(action.parameters(), mentioned);
        }
        return withoutDescriptors(refs)
            .stream()
            .filter(
                ref ->
                    ref.kind() == PlanningResourceKind.DASHBOARD_DATA ||
                    mentioned.contains(ref.ref()) ||
                    mentioned.contains(ref.resourceId())
            )
            .toList();
    }

    private static void addSource(List<ResourceRef> refs, Map<?, ?> binding) {
        String source = String.valueOf(binding.get("sourceId"));
        if (
            refs
                .stream()
                .anyMatch(
                    ref ->
                        ref.kind() == PlanningResourceKind.SOURCE && ref.resourceId().equals(source)
                )
        ) {
            return;
        }
        refs.add(
            new ResourceRef(
                UUID.randomUUID().toString(),
                PlanningResourceKind.SOURCE,
                source,
                Map.of("deviceId", String.valueOf(binding.get("deviceId")))
            )
        );
    }

    private static List<ResourceRef> withoutDescriptors(List<ResourceRef> refs) {
        return refs
            .stream()
            .filter(ref -> ref.kind() != PlanningResourceKind.WIDGET_DESCRIPTOR)
            .toList();
    }

    private static void collect(Object value, Set<String> strings) {
        if (value instanceof String text) {
            strings.add(text);
        } else if (value instanceof Map<?, ?> map) {
            map.values().forEach(item -> collect(item, strings));
        } else if (value instanceof Collection<?> values) {
            values.forEach(item -> collect(item, strings));
        }
    }
}
