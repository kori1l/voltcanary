package com.voltcanary.aiagent.vehicle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import lombok.RequiredArgsConstructor;

/** Reads what the user submitted for a turn and checks proposed commands against the skill schema. */
@RequiredArgsConstructor
public final class VehicleInputs {

    private final IntentPlanStore plans;
    private final ProtocolValidator validator;
    private final ObjectMapper mapper;

    JsonNode submitted(OrchestrationPorts.Session session, IntentPlans.ModelInput input) {
        return validator.parse(
            plans.request(session.owner(), input.state().planId(), input.token().requestId())
        );
    }

    void requireCommand(JsonNode payload) {
        validator.validateRegistered(VehicleMonitoringSkill.schema(mapper), payload);
    }
}
