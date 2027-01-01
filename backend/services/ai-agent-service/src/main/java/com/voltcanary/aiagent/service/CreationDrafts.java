package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.domain.DashboardCompositionLimits;
import com.voltcanary.aiagent.domain.DashboardOperation;
import com.voltcanary.aiagent.i18n.AssistantLanguage;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.model.PlanningFailure;
import com.voltcanary.aiagent.port.TraceStatus;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Prepared;
import com.voltcanary.aiagent.service.CreationTaskPlanning.PreparedTask;
import com.voltcanary.aiagent.trace.AssistantTrace;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;

/** Asks the model for a creation draft and repairs a rejected dashboard with a bounded retry. */
@RequiredArgsConstructor
final class CreationDrafts {

    private static final int MAX_COMPOSITION_REPAIRS = 2;

    record Request(
        AuthenticatedUser user,
        String message,
        Map<String, Object> input,
        UUID providerId,
        UUID modelId,
        String authorization,
        boolean dashboard,
        Function<AgentPlan, PreparedTask> restore,
        Consumer<String> confirmedName
    ) {}

    /** Either a draft with its context or a review that was already saved and is only selected. */
    record Draft(AgentPlan plan, Prepared context, PreparedTask savedReview) {
        private Draft(AgentPlan plan, Prepared context) {
            this(plan, context, null);
        }
    }

    private final ActionPlanner planner;
    private final DashboardCreationCompiler dashboards;
    private final ObjectMapper mapper;

    Draft prepare(Request request, Prepared context) {
        for (int attempt = 0; ; attempt++) {
            var plan = ask(request, context);
            if (asksForKnownDeviceName(request, plan, context)) {
                context = withContext(
                    context,
                    Map.of(
                        "deviceIntentRepair",
                        "The device name is already supplied in context.name. Preserve it and prepare the device; ask only about genuinely unknown fields."
                    )
                );
                plan = ask(request, context);
            }
            boolean dashboardTask = PlanningTaskKind.DASHBOARD.selected(request.input());
            if (
                dashboardTask &&
                TaskConversationMemory.asksKnown(plan.clarification(), context.context())
            ) {
                return new Draft(
                    unprepared(
                        plan,
                        AssistantMessages.UNABLE_TO_FINISH_PREPARATION_SUPPLIED_VALUES_HAVE_BEEN_PRESERVED.text()
                    ),
                    context
                );
            }
            if (selectsReview(request, plan, "restoreSteps")) {
                return new Draft(null, null, request.restore().apply(plan));
            }
            if (
                dashboardTask &&
                request.input().get("name") instanceof String knownName &&
                plan
                    .actions()
                    .stream()
                    .noneMatch(action -> action.parameters().containsKey("protocol"))
            ) {
                plan = withConfirmedName(plan, knownName);
            }
            context = withProposedName(request, plan, context);
            try {
                if (selectsReview(request, plan, "protocol")) {
                    var selection = savedReviewSelection(plan, context);
                    if (selection != null) {
                        return new Draft(null, null, request.restore().apply(selection));
                    }
                }
                return new Draft(compiled(request, plan, context), context);
            } catch (DashboardSourceChoiceRequired selection) {
                AssistantTrace.event(
                    "COMPILATION",
                    TraceStatus.FAILED,
                    "SOURCE_SELECTION_REQUIRED",
                    Map.of()
                );
                return new Draft(selection.question(plan), context);
            } catch (DashboardPreparationRejected rejected) {
                AssistantTrace.event(
                    "COMPILATION",
                    TraceStatus.FAILED,
                    "PREPARATION_REJECTED",
                    Map.of(
                        "check",
                        rejected.getMessage(),
                        "candidateActions",
                        plan.actions(),
                        "repairIndex",
                        attempt
                    )
                );
                context = withRepair(request, plan, context, rejected);
                if (attempt >= MAX_COMPOSITION_REPAIRS) {
                    return new Draft(
                        unprepared(
                            plan,
                            AssistantMessages.UNABLE_TO_SELECT_COMPATIBLE_SETTINGS_AFTER_REPEATED_ATTEMPTS_THE.text() +
                                (context.context().containsKey("previousDashboardIntent")
                                    ? AssistantMessages.THE_PREVIOUS_VERSION_IS_AVAILABLE_IN_HISTORY.text()
                                    : AssistantMessages.YOU_CAN_RETRY_THE_REQUEST.text())
                        ),
                        context
                    );
                }
            }
        }
    }

    private AgentPlan ask(Request request, Prepared context) {
        return planner.plan(
            request.user(),
            request.message(),
            context.context(),
            request.providerId(),
            request.modelId()
        );
    }

    private static boolean asksForKnownDeviceName(
        Request request,
        AgentPlan plan,
        Prepared context
    ) {
        return (
            !request.dashboard() &&
            context.context().containsKey("originalDeviceRequest") &&
            context.context().containsKey("name") &&
            plan.actions().isEmpty() &&
            plan.explanation() != null &&
            plan.explanation().matches(AssistantLanguage.PATTERN_DEVICE_NAME_QUESTION.value())
        );
    }

    private static AgentPlan unprepared(AgentPlan plan, String explanation) {
        return PlanningFailure.PREPARATION_FAILED.mark(
            plan.revised(AssistantMessages.UNABLE_TO_PREPARE_CHANGES.text(), explanation, List.of())
        );
    }

    private static boolean selectsReview(Request request, AgentPlan plan, String parameter) {
        return (
            request.restore() != null &&
            plan.actions().size() == 1 &&
            plan.actions().getFirst().tool() == AgentTool.CREATE_DASHBOARD &&
            plan.actions().getFirst().parameters().containsKey(parameter)
        );
    }

    /** A valid name is task state even when the remaining generated composition is rejected. */
    private Prepared withProposedName(Request request, AgentPlan plan, Prepared context) {
        for (var action : plan.actions()) {
            if (action.tool() == AgentTool.CREATE_DASHBOARD) {
                String name = DashboardOperationNames.proposed(
                    action.parameters(),
                    operationsEnabled(context)
                );
                if (
                    name != null &&
                    !name.isBlank() &&
                    name.length() <= DashboardCompositionLimits.MAX_NAME_CHARACTERS &&
                    dashboards.explicitName(request.message(), context, name)
                ) {
                    context = withContext(context, Map.of("name", name));
                    request.confirmedName().accept(name);
                }
            }
        }
        return context;
    }

    private static boolean operationsEnabled(Prepared context) {
        return DashboardOperationProtocol.VERSION.equals(
            context.context().get("dashboardPlanningProtocol")
        );
    }

    /** Null when the operations change the dashboard and therefore need a new composition. */
    private AgentPlan savedReviewSelection(AgentPlan plan, Prepared context) {
        if (!operationsEnabled(context)) {
            throw new DashboardPreparationRejected(
                "Semantic operations are disabled for new planning"
            );
        }
        var action = plan.actions().getFirst();
        var envelope = DashboardOperationProtocol.parse(action.parameters(), mapper);
        var operation = envelope.operations().getFirst();
        if (
            !(operation instanceof DashboardOperation.Restore) &&
            !(operation instanceof DashboardOperation.Keep)
        ) {
            return null;
        }
        var result = DashboardOperationCompiler.compile(
            envelope,
            context,
            String.valueOf(context.context().get("dashboardTurnId"))
        );
        return plan.revised(
            plan.summary(),
            plan.explanation(),
            List.of(
                action.withParameters(
                    result.restoreSteps() == 0
                        ? Map.of("keepReview", true)
                        : Map.of("restoreSteps", result.restoreSteps())
                )
            )
        );
    }

    private AgentPlan compiled(Request request, AgentPlan plan, Prepared context) {
        AssistantTrace.event(
            "COMPILATION",
            TraceStatus.STARTED,
            null,
            Map.of("candidateActions", plan.actions())
        );
        var compiled = dashboards.compile(
            plan,
            context,
            request.dashboard(),
            request.authorization()
        );
        AssistantTrace.event(
            "COMPILATION",
            TraceStatus.SUCCEEDED,
            null,
            Map.of("reviewId", compiled.id(), "actions", compiled.actions())
        );
        return compiled;
    }

    private static Prepared withRepair(
        Request request,
        AgentPlan plan,
        Prepared context,
        DashboardPreparationRejected rejected
    ) {
        var repair = new LinkedHashMap<String, Object>();
        repair.put(
            "compositionRepair",
            Map.of(
                "diagnostics",
                rejected.getMessage(),
                "rejectedParameters",
                plan.actions().isEmpty() ? Map.of() : plan.actions().getFirst().parameters(),
                "instruction",
                "Repair this actual preparation failure using compatible catalogue widgets and fields. Preserve the known name and original requested content. Never ask the user to fix schemas or accept empty changes."
            )
        );
        if (context.context().containsKey("previousDashboardIntent")) {
            repair.put(
                "pendingDashboardChange",
                context
                    .context()
                    .getOrDefault(
                        "pendingDashboardChange",
                        DashboardTaskName.latest(request.message(), context.context())
                    )
            );
        }
        return withContext(context, repair);
    }

    private static Prepared withContext(Prepared context, Map<String, Object> updates) {
        var values = new LinkedHashMap<>(context.context());
        values.putAll(updates);
        return new Prepared(context.scope(), Map.copyOf(values), context.refs());
    }

    private static AgentPlan withConfirmedName(AgentPlan plan, String name) {
        return plan.revised(
            plan.summary(),
            plan.explanation(),
            plan
                .actions()
                .stream()
                .map(action -> withName(action, name))
                .toList(),
            plan.clarification()
        );
    }

    private static AgentAction withName(AgentAction action, String name) {
        if (action.tool() != AgentTool.CREATE_DASHBOARD) {
            return action;
        }
        var parameters = new LinkedHashMap<>(action.parameters());
        parameters.put("name", name);
        return action.withParameters(Map.copyOf(parameters));
    }
}
