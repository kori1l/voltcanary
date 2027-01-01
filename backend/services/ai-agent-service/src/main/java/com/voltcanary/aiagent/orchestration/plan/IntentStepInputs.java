package com.voltcanary.aiagent.orchestration.plan;

import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.conflict;
import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.reject;

import com.fasterxml.jackson.databind.node.TextNode;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.TurnSubmit;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;

/** Resolves the inputs of the selected step before a model is asked. */
@RequiredArgsConstructor
final class IntentStepInputs {

    private static final int UNAMBIGUOUS_DASHBOARD_NAME_COUNT = 1;
    private static final int MAX_DASHBOARD_NAME_CHARACTERS = 80;

    private final IntentPlanStore store;
    private final ProtocolValidator validator;
    private final ConfirmedInputs inputs;

    IntentTurnNode prepare(IntentTurn turn, TurnSubmit request) {
        String stepId = turn.selectedStep;
        // Keep the accepted immutable review while preparing a candidate. PREPARING/FAILED
        // cannot be confirmed; the durable store retires a replaced review atomically.
        var resolved = new LinkedHashMap<>(inputs.resolve(turn.state, stepId, turn.session));
        boolean refinement =
            turn.state.reviews().containsKey(stepId) ||
            validator
                .parse(
                    store.request(turn.session.owner(), turn.state.planId(), turn.token.requestId())
                )
                .hasNonNull("selectedReviewId");
        if (refinement) {
            // Initial planner literals are proposals, not current values of an accepted review.
            // Receipt/fact and dependency bindings remain mandatory and are never discarded.
            for (var parameter : turn.state.step(stepId).inputs()) {
                if (parameter.binding() instanceof AssistantProtocol.BindingLiteral) {
                    resolved.remove(parameter.field());
                }
            }
        }
        var old = turn.state.step(stepId);
        turn.state = IntentPlans.replace(
            turn.state,
            IntentPlans.step(old, StepStatus.PREPARING, old.reviewId(), old.receiptId(), null),
            PlanStatus.ACTIVE,
            turn.state.pendingQuestion()
        ).contextRequests(List.of());
        turn.resolved = Map.copyOf(resolved);
        bindSelectedName(turn, request);
        return IntentTurnNode.STEP;
    }

    /** A name chosen in the form of a new dashboard is an input, not a model proposal. */
    private void bindSelectedName(IntentTurn turn, TurnSubmit request) {
        var step = turn.state.step(turn.selectedStep);
        if (
            !step.intentId().equals(AgentTool.CREATE_DASHBOARD.name()) ||
            turn.state.reviews().containsKey(step.stepId())
        ) {
            return;
        }
        var names = request
            .selection()
            .stream()
            .filter(item -> "name".equals(item.field()))
            .toList();
        if (names.size() > UNAMBIGUOUS_DASHBOARD_NAME_COUNT) {
            throw reject("AMBIGUOUS_DASHBOARD_NAME");
        }
        if (names.isEmpty()) {
            return;
        }
        String name = names.getFirst().ref();
        if (name.isBlank() || name.length() > MAX_DASHBOARD_NAME_CHARACTERS) {
            throw reject("REQUIREMENT_NAME_INVALID");
        }
        var resolved = new LinkedHashMap<>(turn.resolved);
        var supplied = TextNode.valueOf(name);
        var bound = resolved.putIfAbsent("name", supplied);
        if (bound != null && !supplied.equals(bound)) {
            throw conflict("DASHBOARD_NAME_BINDING_CHANGED");
        }
        turn.resolved = Map.copyOf(resolved);
    }
}
