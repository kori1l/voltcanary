package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.orchestration.context.BoundedSkillRequests;
import com.voltcanary.aiagent.orchestration.context.ConfirmedContext;
import com.voltcanary.aiagent.orchestration.context.ContextLoading;
import com.voltcanary.aiagent.orchestration.context.DialogueContext;
import com.voltcanary.aiagent.orchestration.context.StepContextLoads;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.plan.IntentOrchestration;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.orchestration.routing.AttemptLedger;
import java.time.Clock;
import lombok.RequiredArgsConstructor;

/** Opens the request assembly of a session; loaders spend the budget of the session's policy. */
@RequiredArgsConstructor
public final class PrimaryTurnRequests {

    private final ObjectMapper mapper;
    private final ProtocolValidator validator;
    private final SkillRegistry registry;
    private final IntentPlanStore plans;
    private final ContextLoading loading;
    private final AttemptLedger ledger;
    private final DialogueContext dialogues;
    private final ConfirmedContext confirmed;
    private final Clock clock;

    BoundedSkillRequests open(PrimaryRoutingPolicy routing, IntentOrchestration.Skills skills) {
        return new BoundedSkillRequests(
            mapper,
            validator,
            registry,
            dialogues,
            new StepContextLoads(mapper, validator, plans, loading, ledger, routing.policy()),
            (input, current) -> skills,
            confirmed,
            clock
        );
    }
}
