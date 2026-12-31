package com.voltcanary.aiagent.orchestration.plan;

import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.conflict;
import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.reject;

import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Focus;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.TurnSubmit;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import com.voltcanary.aiagent.port.TraceStatus;
import com.voltcanary.aiagent.trace.AssistantTrace;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Resolves the inputs of the selected step and turns its accepted command into a review. */
final class IntentStepPreparation {

    private static final int UNAMBIGUOUS_DASHBOARD_NAME_COUNT = 1;
    private static final int MAX_DASHBOARD_NAME_CHARACTERS = 80;

    private final IntentPlanStore store;
    private final IntentPlanGraph graph;
    private final OrchestrationPorts.Models models;
    private final OrchestrationPorts.CommandReviews compiler;
    private final OrchestrationPorts.Receipts receipts;
    private final IntentReviewLifecycle lifecycle;
    private final ConfirmedInputs inputs;
    private final IntentOrchestration.Runtime runtime;
    private final IntentTurnJournal journal;

    IntentStepPreparation(
        IntentPlanStore store,
        IntentPlanGraph graph,
        OrchestrationPorts.Models models,
        OrchestrationPorts.CommandReviews compiler,
        OrchestrationPorts.Receipts receipts,
        ConfirmedInputs inputs,
        IntentOrchestration.Runtime runtime,
        IntentTurnJournal journal
    ) {
        this.store = store;
        this.graph = graph;
        this.models = models;
        this.compiler = compiler;
        this.receipts = receipts;
        this.lifecycle = new IntentReviewLifecycle(receipts);
        this.inputs = inputs;
        this.runtime = runtime;
        this.journal = journal;
    }

    IntentTurnNode prepare(IntentTurn turn, TurnSubmit request) {
        String stepId = turn.selectedStep;
        // Keep the accepted immutable review while preparing a candidate. PREPARING/FAILED
        // cannot be confirmed; the durable store retires a replaced review atomically.
        var resolved = new LinkedHashMap<>(inputs.resolve(turn.state, stepId, turn.session));
        boolean refinement =
            turn.state.reviews().containsKey(stepId) ||
            runtime
                .validator()
                .parse(
                    store.request(turn.session.owner(), turn.state.planId(), turn.token.requestId())
                )
                .hasNonNull("selectedReviewId");
        if (refinement) {
            // Initial planner literals are proposals, not current values of an accepted review.
            // Receipt/fact and dependency bindings remain mandatory and are never discarded.
            for (var parameter : turn.state.step(stepId).inputs()) {
                if (
                    parameter.binding() instanceof AssistantProtocol.BindingLiteral
                ) resolved.remove(parameter.field());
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
        ) return;
        var names = request
            .selection()
            .stream()
            .filter(item -> "name".equals(item.field()))
            .toList();
        if (names.size() > UNAMBIGUOUS_DASHBOARD_NAME_COUNT) throw reject(
            "AMBIGUOUS_DASHBOARD_NAME"
        );
        if (names.isEmpty()) return;
        String name = names.getFirst().ref();
        if (name.isBlank() || name.length() > MAX_DASHBOARD_NAME_CHARACTERS) throw reject(
            "REQUIREMENT_NAME_INVALID"
        );
        var resolved = new LinkedHashMap<>(turn.resolved);
        var supplied = runtime.mapper().getNodeFactory().textNode(name);
        var bound = resolved.putIfAbsent("name", supplied);
        if (bound != null && !supplied.equals(bound)) throw conflict(
            "DASHBOARD_NAME_BINDING_CHANGED"
        );
        turn.resolved = Map.copyOf(resolved);
    }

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
            ) throw failure;
            traceRecovery(turn, failure.diagnostic());
            turn.preparationFailure = failure;
            return IntentTurnNode.REPAIR;
        }
        journal.ensureCurrent(turn);
        turn.state = lifecycle.attach(turn.state, turn.selectedStep, skill, review, turn.session);
        turn.reply = prepared.explanation();
        return IntentTurnNode.FINISH;
    }

    private void traceRecovery(IntentTurn turn, AssistantProtocol.Diagnostic diagnostic) {
        try {
            runtime
                .traces()
                .append(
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
        if (replaced != null) receipts.invalidate(replaced, turn.session);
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
