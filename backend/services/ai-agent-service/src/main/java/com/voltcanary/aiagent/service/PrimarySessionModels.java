package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.settings.PrimaryExecutionProfile;
import com.voltcanary.aiagent.adapter.PrimaryModelTransport;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.plan.AgentGraphRunner;
import com.voltcanary.aiagent.orchestration.plan.IntentOrchestration;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.orchestration.plan.RoutedIntentModels;
import com.voltcanary.aiagent.orchestration.routing.ModelRouting;
import com.voltcanary.aiagent.orchestration.routing.RoutedModelCalls;
import java.time.Clock;
import lombok.RequiredArgsConstructor;

/** Opens the model calls of a session under its pinned policy. */
@RequiredArgsConstructor
public final class PrimarySessionModels {

    private final RoutedModelCalls calls;
    private final PrimaryTurnRequests requests;
    private final PrimaryModelRoutes routes;
    private final IntentPlanStore plans;
    private final ProtocolValidator validator;
    private final PrimaryExecutionProfile profile;
    private final AgentGraphRunner graphRunner;
    private final Clock clock;

    RoutedIntentModels open(
        PrimaryRoutingPolicy routing,
        IntentOrchestration.Skills skills,
        ModelRouting.Availability availability,
        PrimaryModelTransport transport
    ) {
        return new RoutedIntentModels(
            calls,
            requests.open(routing, skills),
            routes.open(routing, skills, availability, transport),
            plans,
            validator,
            profile.automaticCorrections(),
            graphRunner,
            clock
        );
    }
}
