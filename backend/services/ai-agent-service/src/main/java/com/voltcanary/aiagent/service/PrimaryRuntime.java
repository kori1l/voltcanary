package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.llm.AiResolvedModel;
import com.voltcanary.aiagent.orchestration.plan.AgentGraphRunner;
import com.voltcanary.aiagent.orchestration.plan.IntentOrchestration;
import com.voltcanary.aiagent.orchestration.plan.IntentOrchestrations;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanActions;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import lombok.RequiredArgsConstructor;

/** Opens the engine of a session. Each phase shares the same A2 ledger and immutable pinned route. */
@RequiredArgsConstructor
public final class PrimaryRuntime {

    public record Engine(
        IntentOrchestration turns,
        IntentPlanActions actions,
        IntentOrchestration.Skills skills,
        String policyId,
        String policyVersion
    ) {}

    private final PrimarySessionRouting sessions;
    private final PrimaryModelConnections connections;
    private final PrimarySessionModels sessionModels;
    private final PrimaryNameConsultation consultations;
    private final PrimaryCommandReviews reviews;
    private final IntentOrchestrations orchestrations;
    private final IntentPlanActions actions;
    private final AgentGraphRunner graphRunner;

    public String graphEngine() {
        return graphRunner.engine();
    }

    public String graphDefinition() {
        return graphRunner.version();
    }

    public IntentPlanActions actions() {
        return actions;
    }

    public Engine engine(OrchestrationPorts.Session session, AiResolvedModel selected) {
        var offer = sessions.offer(session);
        var skills = offer.skills();
        var routing = sessions.policy(selected, offer);
        var transport = connections.transport(session, selected);
        var availability = connections.availability(session, routing);
        var models = sessionModels.open(routing, skills, availability, transport);
        return new Engine(
            orchestrations.open(
                models,
                reviews.open(models, selected),
                consultations.open(skills, routing, availability, transport)
            ),
            actions,
            skills,
            routing.policy().policyId(),
            routing.policy().policyVersion()
        );
    }
}
