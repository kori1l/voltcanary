package com.voltcanary.aiagent.orchestration.plan;

import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.reject;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.PendingQuestion;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.PlannerResponse;
import com.voltcanary.aiagent.orchestration.contract.GoalDisposition;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import java.util.ArrayList;
import java.util.Set;
import lombok.RequiredArgsConstructor;

/** Applies a planner response to the plan of the turn and names the node that continues it. */
@RequiredArgsConstructor
final class IntentPlannerDecisions {

    private final IntentPlanStore store;
    private final IntentPlanGraph graph;
    private final OrchestrationPorts.Receipts receipts;
    private final ObjectMapper mapper;
    private final ProtocolValidator validator;
    private final IntentTurnJournal journal;

    IntentTurnNode apply(IntentTurn turn, PlannerResponse decision, boolean prepare) {
        journal.ensureCurrent(turn);
        validator.validate("plannerResponse", mapper.valueToTree(decision));
        switch (decision.decision()) {
            case PLAN, AMEND -> {
                applyPlan(turn, decision);
                if (prepare) {
                    var ready = turn.state
                        .steps()
                        .stream()
                        .filter(step -> step.status() == StepStatus.READY)
                        .findFirst();
                    if (ready.isPresent()) {
                        turn.selectedStep = ready.get().stepId();
                        return IntentTurnNode.PREPARE;
                    }
                }
                turn.reply = decision.explanation();
            }
            case CONTINUE -> {
                var step = turn.state.step(decision.targetStepId());
                if (
                    !Set.of(
                        StepStatus.READY,
                        StepStatus.WAITING_INPUT,
                        StepStatus.WAITING_CONFIRMATION
                    ).contains(step.status())
                ) {
                    throw reject("STEP_NOT_CONTINUABLE");
                }
                if (prepare) {
                    turn.selectedStep = step.stepId();
                    return IntentTurnNode.PREPARE;
                }
                turn.reply = decision.explanation();
            }
            case ASK -> {
                addGoals(turn, decision);
                turn.state = withStatus(
                    turn.state,
                    PlanStatus.WAITING_INPUT,
                    turn.question(null, decision.question())
                );
                turn.reply = decision.question().text();
            }
            case GREETING -> {
                if (
                    turn.state.steps().isEmpty() &&
                    turn.state.goals().isEmpty() &&
                    turn.state.pendingQuestion() == null
                ) {
                    turn.state = withStatus(turn.state, PlanStatus.SUCCEEDED, null);
                }
                turn.reply = decision.explanation();
            }
            case TARGET_UNRESOLVED, UNSUPPORTED -> {
                turn.state = withStatus(turn.state, PlanStatus.FAILED, null);
                turn.reply = decision.explanation();
            }
            default -> throw reject("UNKNOWN_PLANNER_DECISION");
        }
        return IntentTurnNode.FINISH;
    }

    /** Reviews of steps that the new plan no longer contains lose their approval. */
    private void applyPlan(IntentTurn turn, PlannerResponse decision) {
        var previousReviews = turn.state.reviews();
        turn.state = graph.apply(
            turn.state,
            decision,
            store.sourceMessages(turn.session.owner(), turn.state.conversationId()),
            store.latestInput(turn.session.owner(), turn.state.planId()).messageId().toString(),
            true,
            turn.skills.authorized(),
            turn.skills.capabilities()
        );
        previousReviews.forEach((id, review) -> {
            if (!turn.state.reviews().containsKey(id)) {
                receipts.invalidate(review, turn.session);
            }
        });
    }

    private void addGoals(IntentTurn turn, PlannerResponse decision) {
        if (decision.proposedGoals().isEmpty()) {
            return;
        }
        var goals = new ArrayList<>(turn.state.goals());
        var sources = store.sourceMessages(turn.session.owner(), turn.state.conversationId());
        for (var goal : decision.proposedGoals()) {
            if (
                !sources.contains(goal.sourceMessageId()) ||
                goals.stream().anyMatch(old -> old.goalId().equals(goal.goalId()))
            ) {
                throw reject("GOAL_PROVENANCE_OR_ID");
            }
            goals.add(
                new AssistantProtocol.Goal(
                    goal.goalId(),
                    goal.sourceMessageId(),
                    goal.text(),
                    GoalDisposition.PENDING,
                    null
                )
            );
        }
        turn.state = turn.state.revise(
            turn.state.revision(),
            turn.state.status(),
            turn.state.steps(),
            goals,
            turn.state.facts(),
            turn.state.pendingQuestion(),
            turn.state.focus(),
            turn.state.skills(),
            turn.state.reviews(),
            turn.state.outputs()
        );
    }

    private static IntentPlans.State withStatus(
        IntentPlans.State state,
        PlanStatus status,
        PendingQuestion question
    ) {
        return state.revise(
            state.revision(),
            status,
            state.steps(),
            state.goals(),
            state.facts(),
            question,
            state.focus(),
            state.skills(),
            state.reviews(),
            state.outputs()
        );
    }
}
