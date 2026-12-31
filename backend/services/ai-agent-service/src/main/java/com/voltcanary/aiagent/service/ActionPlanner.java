package com.voltcanary.aiagent.service;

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
import com.voltcanary.aiagent.security.AuthenticatedUser;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ActionPlanner {

    private static final String SYSTEM_PROMPT = AssistantLanguage.PROMPT_PLANNER_SYSTEM.value();

    private final List<LlmPlanProvider> llmPlanProviders;
    private final LlmPlanSanitizer llmPlanSanitizer;
    private final AiModelResolver aiModelResolver;
    private final AiModelAdapterRegistry adapterRegistry;
    private final AiAgentModelRunRecorder runRecorder;

    public AgentPlan plan(
        AuthenticatedUser user,
        String message,
        Map<String, Object> context,
        UUID providerId,
        UUID modelConfigId
    ) {
        AgentPlan fallback = RuleBasedPlanning.plan(user, message, context);
        var resolvedModel = aiModelResolver.resolve(user, providerId, modelConfigId);
        if (resolvedModel.isPresent()) {
            AiResolvedModel model = resolvedModel.get();
            long started = System.currentTimeMillis();
            boolean refinement = DashboardRefinementPrompt.applies(context);
            String modelMessage =
                refinement || context.containsKey("dashboardWidgetTypes")
                    ? DashboardTaskName.latest(message, context)
                    : message;
            if (context.containsKey("originalDeviceRequest")) modelMessage =
                DashboardTaskName.latest(message, context);
            String modelPrompt = SYSTEM_PROMPT;
            if (refinement) modelPrompt = DashboardRefinementPrompt.SYSTEM;
            else if (context.containsKey("dashboardWidgetTypes")) modelPrompt =
                DashboardCreationPrompt.SYSTEM;
            if (
                DashboardOperationProtocol.VERSION.equals(context.get("dashboardPlanningProtocol"))
            ) modelPrompt = DashboardOperationPrompt.SYSTEM;
            if (
                !context.containsKey("dashboardWidgetTypes") &&
                context.containsKey("deviceSetupCapabilities")
            ) {
                modelPrompt +=
                    "\nSupported device setup extension: HSL_HFP is available through a fixed server adapter. " +
                    "For a user's explicit HSL connection request propose ONE CREATE_DEVICE with the ordinary name/type fields. " +
                    "The server derives and reviews the HSL bus/tram identity from the original user request and connects it after confirmation. " +
                    "Do not add connector tools or connection parameters yourself. Do not claim live data before execution verifies it. " +
                    "This supported HSL setup supersedes the generic statement that source setup is manual; other integrations remain manual. " +
                    "A known context.name is authoritative. A plain answer to a name question supplies the exact name; do not ask again.";
            }
            if (
                context.containsKey("originalDeviceRequest") &&
                !context.containsKey("dashboardWidgetTypes")
            ) {
                modelPrompt = DeviceCreationPrompt.SYSTEM;
            }
            try {
                LlmPlanDraft draft = ModelAttempt.plan(
                    adapterRegistry,
                    new AiModelPlanRequest(
                        user.accountId(),
                        user.userId(),
                        modelMessage,
                        DashboardModelContext.forModel(context),
                        modelPrompt,
                        model
                    )
                );
                boolean invalidComposition =
                    DashboardCompositionRepair.required(draft, context) ||
                    (context.containsKey("dashboardWidgetTypes") &&
                        (draft.actions() == null || draft.actions().isEmpty()) &&
                        draft.clarification() == null);
                if (
                    invalidComposition ||
                    ((draft.actions() == null || draft.actions().isEmpty()) &&
                        draft.clarification() != null &&
                        (!draft.clarification().bounded() ||
                            TaskConversationMemory.asksKnown(draft.clarification(), context)))
                ) {
                    var repair = new LinkedHashMap<>(DashboardModelContext.forModel(context));
                    repair.put("taskMemory", TaskConversationMemory.facts(context));
                    if (invalidComposition) repair.put(
                        "compositionRepair",
                        DashboardCompositionRepair.context(draft)
                    );
                    repair.put(
                        "clarificationRepair",
                        "Reuse all known taskMemory fields. For genuinely missing fields include concrete suggestedValues, not another request for input. Return a full root JSON response with explanation and clarification."
                    );
                    com.voltcanary.aiagent.trace.AssistantTrace.event(
                        "REPAIR",
                        "OBSERVED",
                        "INVALID_COMPOSITION_OR_QUESTION",
                        Map.of("invalidComposition", invalidComposition)
                    );
                    draft = ModelAttempt.plan(
                        adapterRegistry,
                        new AiModelPlanRequest(
                            user.accountId(),
                            user.userId(),
                            modelMessage,
                            Map.copyOf(repair),
                            modelPrompt,
                            model
                        )
                    );
                    if (
                        (draft.actions() == null || draft.actions().isEmpty()) &&
                        TaskConversationMemory.asksKnown(draft.clarification(), context)
                    ) throw new IllegalArgumentException("Repeated known task fields");
                }
                if (
                    DashboardCompositionRepair.required(draft, context)
                ) throw new IllegalArgumentException("Dashboard refinement requires bounded edits");
                draft = DeviceOutputNormalization.normalize(draft, context);
                AgentPlan plan = llmPlanSanitizer.sanitize(user, message, draft, fallback);
                if (
                    context.containsKey("originalDeviceRequest") &&
                    !context.containsKey("dashboardWidgetTypes") &&
                    plan.safetyNotes().contains("MODEL_CONTRACT_REJECTED")
                ) {
                    var repair = new LinkedHashMap<>(DashboardModelContext.forModel(context));
                    repair.put(
                        "deviceContractRepair",
                        "The previous device output used unsupported fields. Return one CREATE_DEVICE with only name, type, deviceTypeRef, locationRef, manufacturer, model. " +
                            "Use type VEHICLE when requested; deviceTypeRef must be an offered catalogue ref, never a UUID or typeRef. Preserve originalDeviceRequest and known facts. The server owns connection setup; omit connection/network/credential fields."
                    );
                    com.voltcanary.aiagent.trace.AssistantTrace.event(
                        "REPAIR",
                        "OBSERVED",
                        "DEVICE_CONTRACT_REJECTED",
                        Map.of("budget", 1)
                    );
                    draft = ModelAttempt.plan(
                        adapterRegistry,
                        new AiModelPlanRequest(
                            user.accountId(),
                            user.userId(),
                            modelMessage,
                            Map.copyOf(repair),
                            modelPrompt,
                            model
                        )
                    );
                    plan = llmPlanSanitizer.sanitize(
                        user,
                        message,
                        DeviceOutputNormalization.normalize(draft, context),
                        fallback
                    );
                }
                runRecorder.record(
                    user.accountId(),
                    user.userId(),
                    model,
                    "SUCCESS",
                    System.currentTimeMillis() - started,
                    null,
                    null,
                    plan.id()
                );
                return withModelMetadata(plan, model, false);
            } catch (Exception exception) {
                UUID planId = UUID.randomUUID();
                boolean outputLimit = exception instanceof IncompleteModelResponseException;
                String code = outputLimit
                    ? PlanningFailure.MODEL_OUTPUT_LIMIT.name()
                    : PlanningFailure.PROVIDER_FAILED.name();
                String reason = exception.getClass().getSimpleName();
                if (
                    java.util.Set.of(
                        "Repeated known task fields",
                        "Dashboard refinement requires bounded edits",
                        "Model response must include a user-visible explanation",
                        "LLM output does not contain a JSON object"
                    ).contains(String.valueOf(exception.getMessage()))
                ) reason += ": " + exception.getMessage();
                runRecorder.record(
                    user.accountId(),
                    user.userId(),
                    model,
                    "FAILED",
                    System.currentTimeMillis() - started,
                    code,
                    reason,
                    planId
                );
                return new AgentPlan(
                    planId,
                    user.userId(),
                    message,
                    AssistantMessages.CLARIFICATION_REQUIRED.text(),
                    outputLimit
                        ? AssistantMessages.THE_MODEL_EXHAUSTED_THE_CONFIGURED_RESPONSE_BUDGET_INCREASE_MAXIMUM_2.text()
                        : AssistantMessages.THE_SELECTED_MODEL_DID_NOT_PREPARE_A_VERIFIABLE_PLAN.text(),
                    List.of("Provider request failed; no alternate model was selected.", code),
                    List.of(),
                    Instant.now(),
                    model.provider().getProviderType().name(),
                    model.provider().getName(),
                    model.modelConfig().getModelId(),
                    model.provider().getId(),
                    model.modelConfig().getId(),
                    false
                );
            }
        }
        for (LlmPlanProvider provider : llmPlanProviders) {
            var draft = provider.plan(message, context);
            if (draft.isPresent()) {
                LlmPlanDraft llmPlanDraft = draft.get();
                return llmPlanSanitizer.sanitize(
                    user,
                    message,
                    DeviceOutputNormalization.normalize(llmPlanDraft, context),
                    fallback
                );
            }
        }
        com.voltcanary.aiagent.trace.AssistantTrace.event(
            "PLANNER",
            "OBSERVED",
            "RULES_FALLBACK",
            Map.of("actionCount", fallback.actions().size())
        );
        return fallback;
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
