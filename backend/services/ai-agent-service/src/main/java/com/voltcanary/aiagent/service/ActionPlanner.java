package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.domain.ModelRunStatus;
import com.voltcanary.aiagent.i18n.AnswerLanguage;
import com.voltcanary.aiagent.i18n.AssistantLanguage;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.llm.AiResolvedModel;
import com.voltcanary.aiagent.llm.LlmPlanDraft;
import com.voltcanary.aiagent.llm.LlmPlanProvider;
import com.voltcanary.aiagent.llm.LlmPlanSanitizer;
import com.voltcanary.aiagent.llm.adapter.AiAgentModelRunRecorder;
import com.voltcanary.aiagent.llm.adapter.AiModelAdapterRegistry;
import com.voltcanary.aiagent.llm.adapter.AiModelPlanRequest;
import com.voltcanary.aiagent.llm.adapter.AiModelResolver;
import com.voltcanary.aiagent.llm.adapter.IncompleteModelResponseException;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.PlanningFailure;
import com.voltcanary.aiagent.port.TraceStatus;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.aiagent.trace.AssistantTrace;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ActionPlanner {

    private static final String SYSTEM_PROMPT = AssistantLanguage.PROMPT_PLANNER_SYSTEM.value();

    private static final String WIDGET_TYPES = "dashboardWidgetTypes";
    private static final String DEVICE_REQUEST = "originalDeviceRequest";
    private static final String REPEATED_KNOWN_FIELDS = "Repeated known task fields";
    private static final String BOUNDED_EDITS_REQUIRED =
        "Dashboard refinement requires bounded edits";
    /** Failures whose fixed text is safe to store with the run; others keep only their type. */
    private static final Set<String> REPORTED_REASONS = Set.of(
        REPEATED_KNOWN_FIELDS,
        BOUNDED_EDITS_REQUIRED,
        "Model response must include a user-visible explanation",
        "LLM output does not contain a JSON object"
    );
    private static final String HSL_SETUP_EXTENSION =
        "\nSupported device setup extension: HSL_HFP is available through a fixed server adapter. " +
        "For a user's explicit HSL connection request propose ONE CREATE_DEVICE with the ordinary name/type fields. " +
        "The server derives and reviews the HSL bus/tram identity from the original user request and connects it after confirmation. " +
        "Do not add connector tools or connection parameters yourself. Do not claim live data before execution verifies it. " +
        "This supported HSL setup supersedes the generic statement that source setup is manual; other integrations remain manual. " +
        "A known context.name is authoritative. A plain answer to a name question supplies the exact name; do not ask again.";
    private static final String CLARIFICATION_REPAIR =
        "Reuse all known taskMemory fields. For genuinely missing fields include concrete suggestedValues, not another request for input. Return a full root JSON response with explanation and clarification.";
    private static final String DEVICE_CONTRACT_REPAIR =
        "The previous device output used unsupported fields. Return one CREATE_DEVICE with only name, type, deviceTypeRef, locationRef, manufacturer, model. " +
        "Use type VEHICLE when requested; deviceTypeRef must be an offered catalogue ref, never a UUID or typeRef. Preserve originalDeviceRequest and known facts. The server owns connection setup; omit connection/network/credential fields.";

    private final List<LlmPlanProvider> llmPlanProviders;
    private final LlmPlanSanitizer llmPlanSanitizer;
    private final AiModelResolver aiModelResolver;
    private final AiModelAdapterRegistry adapterRegistry;
    private final AiAgentModelRunRecorder runRecorder;
    private final Clock clock;

    public AgentPlan plan(
        AuthenticatedUser user,
        String message,
        Map<String, Object> context,
        UUID providerId,
        UUID modelConfigId
    ) {
        AgentPlan fallback = RuleBasedPlanning.plan(user, message, context, clock);
        var model = aiModelResolver.resolve(user, providerId, modelConfigId);
        if (model.isPresent()) {
            return planWithModel(
                new ModelRequest(
                    user,
                    message,
                    context,
                    model.get(),
                    modelMessage(message, context),
                    AnswerLanguage.require(systemPrompt(context)),
                    fallback
                )
            );
        }
        for (LlmPlanProvider provider : llmPlanProviders) {
            var draft = provider.plan(message, context);
            if (draft.isPresent()) {
                return llmPlanSanitizer.sanitize(
                    user,
                    message,
                    DeviceOutputNormalization.normalize(draft.get(), context),
                    fallback
                );
            }
        }
        AssistantTrace.event(
            "PLANNER",
            TraceStatus.OBSERVED,
            "RULES_FALLBACK",
            Map.of("actionCount", fallback.actions().size())
        );
        return fallback;
    }

    /** One planning request to the model the user selected; repairs of its answer reuse it. */
    private record ModelRequest(
        AuthenticatedUser user,
        String message,
        Map<String, Object> context,
        AiResolvedModel model,
        String modelMessage,
        String systemPrompt,
        AgentPlan fallback
    ) {
        private boolean dashboard() {
            return context.containsKey(WIDGET_TYPES);
        }
    }

    private static String modelMessage(String message, Map<String, Object> context) {
        return DashboardRefinementPrompt.applies(context) ||
            context.containsKey(WIDGET_TYPES) ||
            context.containsKey(DEVICE_REQUEST)
            ? DashboardTaskName.latest(message, context)
            : message;
    }

    private static String systemPrompt(Map<String, Object> context) {
        boolean dashboard = context.containsKey(WIDGET_TYPES);
        if (context.containsKey(DEVICE_REQUEST) && !dashboard) {
            return DeviceCreationPrompt.SYSTEM;
        }
        String prompt = SYSTEM_PROMPT;
        if (DashboardRefinementPrompt.applies(context)) {
            prompt = DashboardRefinementPrompt.SYSTEM;
        } else if (dashboard) {
            prompt = DashboardCreationPrompt.SYSTEM;
        }
        if (DashboardOperationProtocol.VERSION.equals(context.get("dashboardPlanningProtocol"))) {
            prompt = DashboardOperationPrompt.SYSTEM;
        }
        return !dashboard && context.containsKey("deviceSetupCapabilities")
            ? prompt + HSL_SETUP_EXTENSION
            : prompt;
    }

    private AgentPlan planWithModel(ModelRequest request) {
        long startedNanos = System.nanoTime();
        try {
            var draft = acceptableDraft(request);
            var plan = llmPlanSanitizer.sanitize(
                request.user(),
                request.message(),
                draft,
                request.fallback()
            );
            if (
                request.context().containsKey(DEVICE_REQUEST) &&
                !request.dashboard() &&
                plan.safetyNotes().contains("MODEL_CONTRACT_REJECTED")
            ) {
                plan = repairedDevicePlan(request);
            }
            record(request, ModelRunStatus.SUCCESS, startedNanos, null, null, plan.id());
            return withModelMetadata(plan, request.model(), false);
        } catch (Exception failure) {
            return failedPlan(request, failure, startedNanos);
        }
    }

    /** The first answer, or one repaired answer when it is unusable or asks for known values. */
    private LlmPlanDraft acceptableDraft(ModelRequest request) throws Exception {
        var context = request.context();
        var draft = ask(request, DashboardModelContext.forModel(context));
        boolean invalidComposition =
            DashboardCompositionRepair.required(draft, context) ||
            (request.dashboard() && withoutActions(draft) && draft.clarification() == null);
        if (
            invalidComposition ||
            (withoutActions(draft) &&
                draft.clarification() != null &&
                (!draft.clarification().bounded() ||
                    TaskConversationMemory.asksKnown(draft.clarification(), context)))
        ) {
            var repair = new LinkedHashMap<>(DashboardModelContext.forModel(context));
            repair.put("taskMemory", TaskConversationMemory.facts(context));
            if (invalidComposition) {
                repair.put("compositionRepair", DashboardCompositionRepair.context(draft));
            }
            repair.put("clarificationRepair", CLARIFICATION_REPAIR);
            AssistantTrace.event(
                "REPAIR",
                TraceStatus.OBSERVED,
                "INVALID_COMPOSITION_OR_QUESTION",
                Map.of("invalidComposition", invalidComposition)
            );
            draft = ask(request, Map.copyOf(repair));
            if (
                withoutActions(draft) &&
                TaskConversationMemory.asksKnown(draft.clarification(), context)
            ) {
                throw new IllegalArgumentException(REPEATED_KNOWN_FIELDS);
            }
        }
        if (DashboardCompositionRepair.required(draft, context)) {
            throw new IllegalArgumentException(BOUNDED_EDITS_REQUIRED);
        }
        return DeviceOutputNormalization.normalize(draft, context);
    }

    private AgentPlan repairedDevicePlan(ModelRequest request) throws Exception {
        var repair = new LinkedHashMap<>(DashboardModelContext.forModel(request.context()));
        repair.put("deviceContractRepair", DEVICE_CONTRACT_REPAIR);
        AssistantTrace.event(
            "REPAIR",
            TraceStatus.OBSERVED,
            "DEVICE_CONTRACT_REJECTED",
            Map.of("budget", 1)
        );
        return llmPlanSanitizer.sanitize(
            request.user(),
            request.message(),
            DeviceOutputNormalization.normalize(
                ask(request, Map.copyOf(repair)),
                request.context()
            ),
            request.fallback()
        );
    }

    private LlmPlanDraft ask(
        ModelRequest request,
        Map<String, Object> modelContext
    ) throws Exception {
        return ModelAttempt.plan(
            adapterRegistry,
            new AiModelPlanRequest(
                request.user().accountId(),
                request.user().userId(),
                request.modelMessage(),
                modelContext,
                request.systemPrompt(),
                request.model()
            )
        );
    }

    private static boolean withoutActions(LlmPlanDraft draft) {
        return draft.actions() == null || draft.actions().isEmpty();
    }

    private AgentPlan failedPlan(ModelRequest request, Exception failure, long startedNanos) {
        UUID planId = UUID.randomUUID();
        boolean outputLimit = failure instanceof IncompleteModelResponseException;
        String code = outputLimit
            ? PlanningFailure.MODEL_OUTPUT_LIMIT.name()
            : PlanningFailure.PROVIDER_FAILED.name();
        String reason = failure.getClass().getSimpleName();
        if (REPORTED_REASONS.contains(String.valueOf(failure.getMessage()))) {
            reason += ": " + failure.getMessage();
        }
        record(request, ModelRunStatus.FAILED, startedNanos, code, reason, planId);
        var model = request.model();
        return new AgentPlan(
            planId,
            request.user().userId(),
            request.message(),
            AssistantMessages.CLARIFICATION_REQUIRED.text(),
            outputLimit
                ? AssistantMessages.THE_MODEL_EXHAUSTED_THE_CONFIGURED_RESPONSE_BUDGET_INCREASE_MAXIMUM_2.text()
                : AssistantMessages.THE_SELECTED_MODEL_DID_NOT_PREPARE_A_VERIFIABLE_PLAN.text(),
            List.of("Provider request failed; no alternate model was selected.", code),
            List.of(),
            clock.instant(),
            model.provider().getProviderType().name(),
            model.provider().getName(),
            model.modelConfig().getModelId(),
            model.provider().getId(),
            model.modelConfig().getId(),
            false
        );
    }

    private void record(
        ModelRequest request,
        ModelRunStatus status,
        long startedNanos,
        String code,
        String reason,
        UUID planId
    ) {
        runRecorder.record(
            request.user().accountId(),
            request.user().userId(),
            request.model(),
            status,
            Duration.ofNanos(System.nanoTime() - startedNanos).toMillis(),
            code,
            reason,
            planId
        );
    }

    public AgentPlan plan(AuthenticatedUser user, String message, Map<String, Object> context) {
        return plan(user, message, context, null, null);
    }

    private AgentPlan withModelMetadata(
        AgentPlan plan,
        AiResolvedModel model,
        boolean fallbackUsed
    ) {
        return new AgentPlan(
            plan.id(),
            plan.userId(),
            plan.userMessage(),
            plan.summary(),
            plan.explanation(),
            plan.safetyNotes(),
            plan.actions(),
            plan.createdAt(),
            model.provider().getProviderType().name(),
            model.provider().getName(),
            model.modelConfig().getModelId(),
            model.provider().getId(),
            model.modelConfig().getId(),
            fallbackUsed,
            plan.clarification()
        );
    }
}
