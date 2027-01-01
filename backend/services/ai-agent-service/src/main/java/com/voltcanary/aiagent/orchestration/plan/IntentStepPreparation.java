package com.voltcanary.aiagent.orchestration.plan;

import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Focus;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import com.voltcanary.aiagent.port.AssistantTraceRecorder;
import com.voltcanary.aiagent.port.TraceStatus;
import com.voltcanary.aiagent.trace.AssistantTrace;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;

/** Turns the accepted command of the selected step into a review. */
@RequiredArgsConstructor
final class IntentStepPreparation {

    private final IntentPlanGraph graph;
    private final OrchestrationPorts.Models models;
    private final OrchestrationPorts.CommandReviews compiler;
    private final OrchestrationPorts.Receipts receipts;
    private final IntentReviewLifecycle lifecycle;
    private final AssistantTraceRecorder traces;
    private final IntentTurnJournal journal;

    IntentTurnNode compile(IntentTurn turn) {
        var prepared = (AssistantProtocol.StepResponsePrepared) turn.response;
        var skill = graph.skill(
            turn.state,
            turn.selectedStep,
            turn.skills.authorized(),
            turn.skills.capabilities()
        );
        graph.validateCommand(
            skill,
            prepared.command(),
            turn.skills.authorized(),
            turn.skills.capabilities()
        );
        OrchestrationPorts.Prepared review;
        try {
            review = compiler.prepare(
                journal.input(turn, turn.resolved),
                skill,
                prepared.command(),
                turn.session
            );
        } catch (DeviceReviewBlocked blocked) {
            return blockDeviceReview(turn, blocked);
        } catch (StepPreparationFailure failure) {
            if (
                turn.repaired || !models.automaticCorrections() || !failure.diagnostic().retriable()
            ) {
                throw failure;
            }
            traceRecovery(turn, failure.diagnostic());
            turn.preparationFailure = failure;
            return IntentTurnNode.REPAIR;
        }
        journal.ensureCurrent(turn);
        turn.state = lifecycle.attach(turn.state, turn.selectedStep, skill, review, turn.session);
        turn.reply = reply(review.refinement(), prepared.explanation());
        return IntentTurnNode.FINISH;
    }

    /** Checked differences describe an edit. The model's own text is only a labelled comment. */
    private static String reply(OrchestrationPorts.Refinement refinement, String explanation) {
        if (refinement == null || refinement.summary() == null) {
            return explanation;
        }
        return (
            refinement.summary() +
            "\n\n" +
            AssistantMessages.REFINEMENT_MODEL_COMMENT.text().formatted(explanation)
        );
    }

    private void traceRecovery(IntentTurn turn, AssistantProtocol.Diagnostic diagnostic) {
        try {
            traces.append(
                turn.correlation(),
                turn.stable("step:" + turn.selectedStep),
                "PREPARATION",
                TraceStatus.FAILED,
                diagnostic.code(),
                null,
                Map.of(
                    "stepId",
                    turn.selectedStep,
                    "category",
                    diagnostic.category(),
                    "recoveryScheduled",
                    true
                )
            );
        } catch (RuntimeException traceFailure) {
            // Trace availability does not authorize a replay or change the recovery decision.
        }
    }

    private IntentTurnNode blockDeviceReview(IntentTurn turn, DeviceReviewBlocked blocked) {
        journal.ensureCurrent(turn);
        var current = turn.state.step(turn.selectedStep);
        var reviews = new HashMap<>(turn.state.reviews());
        var replaced = reviews.remove(current.stepId());
        if (replaced != null) {
            receipts.invalidate(replaced, turn.session);
        }
        var outputs = new HashMap<>(turn.state.outputs());
        outputs.remove(current.stepId());
        turn.reply = blocked.reply();
        var diagnostic = new AssistantProtocol.Diagnostic(
            DeviceReviewBlocked.DIAGNOSTIC_CATEGORY,
            blocked.reason().name(),
            turn.reply,
            List.of(),
            false
        );
        AssistantTrace.event(
            "PREPARATION",
            TraceStatus.OBSERVED,
            blocked.reason().name(),
            Map.of("stepId", current.stepId(), "existingDeviceCount", blocked.devices().size())
        );
        var step = new AssistantProtocol.StepState(
            current.stepId(),
            current.intentId(),
            current.skillVersion(),
            current.schemaVersion(),
            current.revision() + 1,
            current.dependsOn(),
            current.inputs(),
            current.goalIds(),
            StepStatus.WAITING_INPUT,
            null,
            null,
            diagnostic,
            blocked.devices()
        );
        var pending = blocked.devices().isEmpty()
            ? turn.question(
                  current.stepId(),
                  new AssistantProtocol.Question(
                      turn.reply,
                      List.of(blocked.questionField()),
                      List.of()
                  )
              )
            : null;
        var status = pending == null ? PlanStatus.PAUSED : PlanStatus.WAITING_INPUT;
        var next = IntentPlans.replace(turn.state, step, status, pending);
        var focus = next.focus();
        if (current.stepId().equals(focus.stepId())) {
            focus = new Focus(focus.deviceRef(), focus.dashboardRef(), null, null, focus.origin());
        }
        turn.state = next.revise(
            next.revision(),
            next.status(),
            next.steps(),
            next.goals(),
            next.facts(),
            pending,
            focus,
            next.skills(),
            reviews,
            outputs
        );
        return IntentTurnNode.FINISH;
    }
}
