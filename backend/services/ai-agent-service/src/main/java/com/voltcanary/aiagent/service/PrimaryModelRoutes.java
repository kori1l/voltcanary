package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.adapter.PrimaryModelTransport;
import com.voltcanary.aiagent.orchestration.contract.ModelCallPhase;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.plan.IntentOrchestration;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.orchestration.plan.RoutedIntentModels;
import com.voltcanary.aiagent.orchestration.routing.ModelRouting;
import lombok.RequiredArgsConstructor;

/** Gives each call phase its route, its transport and the check of the proposal it returns. */
@RequiredArgsConstructor
public final class PrimaryModelRoutes {

    private final ObjectMapper mapper;
    private final SkillRegistry registry;
    private final PlannerProposalCheck planner;
    private final PrimaryDomain domain;

    RoutedIntentModels.Policies open(
        PrimaryRoutingPolicy routing,
        IntentOrchestration.Skills skills,
        ModelRouting.Availability availability,
        PrimaryModelTransport transport
    ) {
        return (input, session, phase) ->
            new RoutedIntentModels.Route(
                mapper.valueToTree(routing.policy()),
                routing.selection(phase),
                skills.authorized(),
                skills.capabilities(),
                availability,
                phase == ModelCallPhase.PLANNER
                    ? transport.withPlannerBindings(
                          PrimaryPlannerBindings.scope(registry, input, skills)
                      )
                    : transport,
                proposal -> check(input, session, skills, phase, proposal)
            );
    }

    private void check(
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session,
        IntentOrchestration.Skills skills,
        ModelCallPhase phase,
        JsonNode proposal
    ) {
        if (phase == ModelCallPhase.PLANNER) {
            planner.validate(input, session, skills, proposal);
        } else if (phase != ModelCallPhase.VERIFY) {
            domain.validateProposal(input, proposal);
        }
    }
}
