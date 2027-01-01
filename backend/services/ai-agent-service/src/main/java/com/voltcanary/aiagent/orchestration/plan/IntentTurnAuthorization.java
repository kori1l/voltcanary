package com.voltcanary.aiagent.orchestration.plan;

import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.conflict;
import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.reject;

import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Focus;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.TurnSubmit;
import com.voltcanary.aiagent.orchestration.contract.FocusOrigin;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import java.util.ArrayList;
import lombok.RequiredArgsConstructor;

/** Rechecks what the plan already owns and chooses where the turn starts. */
@RequiredArgsConstructor
final class IntentTurnAuthorization {

    private static final long INITIAL_RESOURCE_CURSOR = 0L;
    private static final int RESOURCE_CONTEXT_PAGE_SIZE = 100;
    private static final int RESOURCE_OVERFLOW_PROBE_SIZE = 1;

    private final IntentPlanStore store;
    private final OrchestrationPorts.Receipts receipts;
    private final ConfirmedInputs inputs;

    IntentTurnNode authorize(IntentTurn turn, TurnSubmit request) {
        importResources(turn);
        for (var fact : turn.state.facts()) {
            if (fact.output() != null) {
                receipts.output(fact.output(), turn.session);
            }
        }
        for (var review : turn.state.reviews().values()) {
            receipts.inspect(review, turn.session);
        }
        if (request.continueStepId() != null) {
            var step = turn.state
                .steps()
                .stream()
                .filter(item -> item.stepId().equals(request.continueStepId()))
                .findFirst();
            if (
                request.selectedReviewId() != null ||
                turn.state.pendingQuestion() != null ||
                step.isEmpty() ||
                !(step.get().status() == StepStatus.READY) ||
                turn.state.reviews().containsKey(request.continueStepId()) ||
                step
                    .get()
                    .dependsOn()
                    .stream()
                    .anyMatch(id -> !(turn.state.step(id).status() == StepStatus.SUCCEEDED))
            ) {
                throw conflict("STEP_NOT_CONTINUABLE");
            }
            turn.selectedStep = request.continueStepId();
            return IntentTurnNode.PREPARE;
        }
        var answered = turn.token.answeredQuestion();
        if (
            request.replyToQuestionId() != null &&
            answered != null &&
            answered.stepId() != null &&
            turn.state.step(answered.stepId()).status() == StepStatus.WAITING_INPUT
        ) {
            turn.selectedStep = answered.stepId();
            turn.allowReplan = true;
            return IntentTurnNode.PREPARE;
        }
        return IntentTurnNode.PLAN;
    }

    private void importResources(IntentTurn turn) {
        var events = store.resources(
            turn.session.owner(),
            turn.state.conversationId(),
            INITIAL_RESOURCE_CURSOR,
            RESOURCE_CONTEXT_PAGE_SIZE
        );
        if (
            events.size() == RESOURCE_CONTEXT_PAGE_SIZE &&
            !store
                .resources(
                    turn.session.owner(),
                    turn.state.conversationId(),
                    events.getLast().sequence(),
                    RESOURCE_OVERFLOW_PROBE_SIZE
                )
                .isEmpty()
        ) {
            throw reject("RESOURCE_CONTEXT_REQUIRES_NARROWING");
        }
        var facts = new ArrayList<>(turn.state.facts());
        for (var event : events) {
            if (facts.stream().noneMatch(item -> item.fact().factId().equals(event.factId()))) {
                facts.add(
                    inputs.fact(
                        event.output(),
                        event.factId(),
                        event.sourceMessageId().toString(),
                        turn.session
                    )
                );
            }
        }
        var focus = turn.state.focus();
        if (focus.origin() == FocusOrigin.NONE && !events.isEmpty()) {
            String device = null;
            String dashboard = null;
            for (var event : events) {
                if (event.output().resourceKind() == PlanningResourceKind.DEVICE) {
                    device = event.factId();
                }
                if (event.output().resourceKind() == PlanningResourceKind.DASHBOARD) {
                    dashboard = event.factId();
                }
            }
            if (device != null || dashboard != null) {
                focus = new Focus(device, dashboard, null, null, FocusOrigin.RECENT_RESULT);
            }
        }
        turn.state = turn.state.revise(
            turn.state.revision(),
            turn.state.status(),
            turn.state.steps(),
            turn.state.goals(),
            facts,
            turn.state.pendingQuestion(),
            focus,
            turn.state.skills(),
            turn.state.reviews(),
            turn.state.outputs()
        );
    }
}
