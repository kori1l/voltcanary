package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.PlannerDecision;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.plan.IntentOrchestration;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanGraph;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.orchestration.routing.ModelProposalRejected;
import java.util.Set;
import lombok.RequiredArgsConstructor;

/** Applies a proposed plan to the current state without storing it, so that the model can correct it. */
@RequiredArgsConstructor
final class PlannerProposalCheck {

    private final ObjectMapper mapper;
    private final ProtocolValidator validator;
    private final SkillRegistry registry;
    private final IntentPlanStore plans;
    private final IntentOrchestration.Skills skills;

    void validate(
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session,
        JsonNode proposal
    ) {
        PrimaryPlannerChecks.validate(input, proposal);
        var decision = validator.read(
            "plannerResponse",
            proposal,
            AssistantProtocol.PlannerResponse.class
        );
        if (
            !Set.of(PlannerDecision.PLAN, PlannerDecision.AMEND).contains(decision.decision())
        ) return;
        try {
            new IntentPlanGraph(registry, validator, mapper).apply(
                input.state(),
                decision,
                plans.sourceMessages(session.owner(), input.state().conversationId()),
                input.currentMessage().messageId().toString(),
                true,
                skills.authorized(),
                skills.capabilities()
            );
        } catch (IntentPlans.Rejected invalid) {
            throw new ModelProposalRejected(
                proposal,
                "Planner graph rejected: " +
                    invalid.getMessage() +
                    ". Use exact facts[].factId for fact_ref and preserve actual planSummary dependencies. A replacement must not depend on a superseded step. " +
                    "Every step goalIds must refer to retained goals or proposedGoals. Preserve retained goals and existing receipts; do not invent references."
            );
        }
    }
}
