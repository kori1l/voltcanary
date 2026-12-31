package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.orchestration.context.WorkflowContextStore;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts.Session;
import com.voltcanary.aiagent.port.PlanStore;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** What the user submitted and selected for the step that is being prepared. */
@RequiredArgsConstructor
public final class PrimaryTurnInputs {

    private static final int MAX_SELECTED_DEVICES = 20;
    private static final int SELECTION_HISTORY_LIMIT = 100;

    private final ProtocolValidator validator;
    private final IntentPlanStore plans;
    private final PlanStore reviews;
    private final WorkflowContextStore contexts;
    private final AuthorizedPlanningContext authority;

    JsonNode submitted(IntentPlans.ModelInput input, Session session) {
        return validator.parse(
            plans.request(session.owner(), input.state().planId(), input.token().requestId())
        );
    }

    String intent(IntentPlans.ModelInput input) {
        return input.state().step(stepId(input)).intentId();
    }

    String stepId(IntentPlans.ModelInput input) {
        return input
            .state()
            .steps()
            .stream()
            .filter(item -> item.status() == StepStatus.PREPARING)
            .findFirst()
            .orElseThrow()
            .stepId();
    }

    List<String> selectedDevices(IntentPlans.ModelInput input, Session session) {
        // Selection is structured persisted input, never a semantic extraction from dialogue.
        var rows = contexts.recentSelections(session.owner(), input.state().conversationId());
        for (var row : rows) {
            var selected = new ArrayList<String>();
            for (var item : row) {
                if (item.field().equals("deviceId")) {
                    selected.add(UUID.fromString(item.ref()).toString());
                }
            }
            if (selected.size() > MAX_SELECTED_DEVICES) {
                throw IntentPlans.reject("SELECTED_DEVICE_LIMIT");
            }
            if (!selected.isEmpty()) {
                return selected.stream().distinct().toList();
            }
        }
        if (rows.size() == SELECTION_HISTORY_LIMIT) {
            throw IntentPlans.reject("SELECTION_HISTORY_REQUIRES_NARROWING");
        }
        return List.of();
    }

    PlanStore.Stored base(IntentPlans.ModelInput input, Session session) {
        var request = submitted(input, session);
        String id = request.path("selectedReviewId").asText(input.state().focus().reviewId());
        if (id == null) {
            return null;
        }
        var value = reviews.find(UUID.fromString(id), session.owner());
        authority.revalidate(value.refs(), session.authorization());
        return value;
    }

    AuthorizedPlanningContext.Prepared cached(IntentPlans.ModelInput input) {
        return contexts
            .load(input.state().planId(), input.token().requestId(), stepId(input))
            .orElse(null);
    }

    void save(IntentPlans.ModelInput input, AuthorizedPlanningContext.Prepared context) {
        contexts.save(input.state().planId(), input.token().requestId(), stepId(input), context);
    }
}
