package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.settings.PrimaryExecutionProfile;
import com.voltcanary.aiagent.adapter.PrimaryOutputCapabilities;
import com.voltcanary.aiagent.adapter.PrimaryPlannerProjection;
import com.voltcanary.aiagent.adapter.PrimaryPromptProjection;
import com.voltcanary.aiagent.llm.AiResolvedModel;
import com.voltcanary.aiagent.orchestration.collaboration.NameConsultation;
import com.voltcanary.aiagent.orchestration.context.BoundedSkillRequests;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.ModelCallPhase;
import com.voltcanary.aiagent.orchestration.contract.ModelOutputMode;
import com.voltcanary.aiagent.orchestration.contract.ModelRoutingMode;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.contract.UnknownPriceBehavior;
import com.voltcanary.aiagent.orchestration.routing.RoutedModelCalls;
import com.voltcanary.aiagent.orchestration.routing.StrictOutputProjection;
import java.math.BigDecimal;
import java.util.List;

/** The routing policy pinned to the selected model; its version covers everything that shapes a prompt. */
record PrimaryRoutingPolicy(
    String model,
    ModelOutputMode outputMode,
    long maxOutputTokens,
    AssistantProtocol.RoutingPolicy policy
) {
    private static final int POLICY_VERSION_DIGEST_CHARACTERS = 20;
    private static final String MAIN_PROFILE = "primary";
    private static final String NAME_PROFILE = "name-assessment";

    /**
     * @param catalogue identity of the widget catalogue search
     * @param skills digest of the offered skill versions
     */
    static PrimaryRoutingPolicy of(
        AiResolvedModel selected,
        PrimaryExecutionProfile profile,
        List<String> intents,
        String catalogue,
        String skills
    ) {
        String model = selected.modelConfig().getId().toString();
        String provider = selected.provider().getId().toString();
        String policyId = "primary-" + model;
        ModelOutputMode outputMode = PrimaryOutputCapabilities.mode(selected);
        long output = Math.min(
            PrimaryModelBudgetPolicy.MAX_OUTPUT_TOKENS,
            selected.modelConfig().getMaxOutputTokens() == null
                ? PrimaryModelBudgetPolicy.MAX_OUTPUT_TOKENS
                : selected.modelConfig().getMaxOutputTokens()
        );
        String version = SkillRegistry.digest(
            selected.modelConfig().getModelId() +
                ":" +
                selected.provider().getBaseUrl() +
                ":" +
                output +
                ":" +
                selected.modelConfig().getTimeoutMs() +
                ":" +
                selected.modelConfig().getTemperature() +
                ":" +
                selected.modelConfig().getTopP() +
                ":" +
                profile +
                ":" +
                outputMode +
                ":" +
                StrictOutputProjection.VERSION +
                ":" +
                PrimaryPlannerGuide.VERSION +
                ":" +
                DashboardAssessmentGuide.VERSION +
                ":" +
                NameConsultation.VERSION +
                ":" +
                SkillRegistry.digest(BoundedSkillRequests.TRUST_POLICY) +
                ":" +
                PrimaryPromptProjection.VERSION +
                ":" +
                PrimaryPlannerProjection.VERSION +
                ":" +
                catalogue +
                ":" +
                skills
        ).substring(0, POLICY_VERSION_DIGEST_CHARACTERS);
        var candidate = new AssistantProtocol.Candidate(
            provider,
            model,
            null,
            PrimaryModelBudgetPolicy.MODEL_CONTEXT_TOKENS,
            PrimaryModelBudgetPolicy.MODEL_INPUT_TOKENS,
            output,
            outputMode,
            null
        );
        var routing = new AssistantProtocol.RoutingPolicy(
            AssistantProtocol.VERSION,
            "routing.policy",
            policyId,
            version,
            ModelRoutingMode.PINNED,
            model,
            List.of(
                new AssistantProtocol.RoutingPolicyProfilesItem(
                    MAIN_PROFILE,
                    intents,
                    profile.modelJudge()
                        ? List.of(
                              ModelCallPhase.PLANNER,
                              ModelCallPhase.STEP,
                              ModelCallPhase.REPAIR,
                              ModelCallPhase.VERIFY
                          )
                        : List.of(
                              ModelCallPhase.PLANNER,
                              ModelCallPhase.STEP,
                              ModelCallPhase.REPAIR
                          ),
                    List.of(candidate),
                    false
                ),
                new AssistantProtocol.RoutingPolicyProfilesItem(
                    NAME_PROFILE,
                    List.of(NameConsultation.ROLE, NameConsultation.CHILD_ROLE),
                    List.of(ModelCallPhase.CONSULT),
                    List.of(candidate),
                    false
                )
            ),
            PrimaryModelBudgetPolicy.turnLimits(),
            PrimaryModelBudgetPolicy.planLimits(),
            UnknownPriceBehavior.RESERVED_UPPER_BOUND,
            PrimaryModelBudgetPolicy.UNKNOWN_COST_UPPER_BOUND_MICROS,
            BigDecimal.ONE,
            null
        );
        return new PrimaryRoutingPolicy(model, outputMode, output, routing);
    }

    RoutedModelCalls.Selection selection(ModelCallPhase phase) {
        return new RoutedModelCalls.Selection(
            phase == ModelCallPhase.CONSULT ? NAME_PROFILE : MAIN_PROFILE,
            phase,
            null,
            maxOutputTokens,
            PrimaryModelBudgetPolicy.PROVIDER_FRAMING_TOKENS
        );
    }
}
