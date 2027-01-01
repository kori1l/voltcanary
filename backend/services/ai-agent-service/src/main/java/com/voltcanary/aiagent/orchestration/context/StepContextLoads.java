package com.voltcanary.aiagent.orchestration.context;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.plan.IntentOrchestration;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.orchestration.routing.AttemptLedger;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Runs the registered loaders of one step while the turn still owns the plan. */
@RequiredArgsConstructor
public final class StepContextLoads {

    private static final int MAX_LOADS_PER_STEP = 16;

    private final ObjectMapper mapper;
    private final ProtocolValidator validator;
    private final IntentPlanStore plans;
    private final ContextLoading loading;
    /** Null together with the policy when loaders may not call a model. */
    private final AttemptLedger ledger;
    private final AssistantProtocol.RoutingPolicy policy;

    JsonNode resultSchema(String loader) {
        return loading.resultSchema(loader);
    }

    void verifyForDispatch(
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session,
        JsonNode results
    ) {
        loading.verifyForDispatch(input, session, results);
    }

    void addInitial(
        ArrayNode results,
        List<String> loaders,
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session
    ) {
        for (String id : loaders) {
            var scoped = loading.initial(id, input, session, () ->
                validator.parse(
                    plans.request(
                        session.owner(),
                        input.state().planId(),
                        input.token().requestId()
                    )
                )
            );
            if (scoped != null) {
                results.add(mapper.valueToTree(scoped));
            }
        }
    }

    void addRequested(
        ArrayNode results,
        List<AssistantProtocol.LoaderRequest> requests,
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session,
        IntentOrchestration.Skills authority,
        String stepId,
        UUID callId
    ) {
        var previousResults = results.deepCopy();
        if (
            requests.isEmpty() ||
            requests.size() > MAX_LOADS_PER_STEP ||
            results.size() + requests.size() > MAX_LOADS_PER_STEP
        ) {
            throw IntentPlans.reject("CONTEXT_LOAD_LIMIT_REACHED");
        }
        for (var request : requests) {
            var current = plans.read(session.owner(), input.state().planId());
            if (
                current.revision() != input.token().revision() ||
                current.status() == PlanStatus.CANCELLED
            ) {
                throw IntentPlans.conflict("MODEL_TURN_NO_LONGER_OWNED");
            }
            var budget =
                ledger == null
                    ? null
                    : new ContextSources.ModelBudget(ledger, policy, stepId, callId);
            results.add(
                mapper.valueToTree(
                    loading.load(
                        input,
                        session,
                        authority,
                        stepId,
                        request,
                        previousResults,
                        budget
                    )
                )
            );
        }
    }
}
