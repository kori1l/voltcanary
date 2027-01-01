package com.voltcanary.aiagent.orchestration.plan;

import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.reject;

import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.model.ActionExecutionStatus;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Diagnostic;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Focus;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Goal;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Manifest;
import com.voltcanary.aiagent.orchestration.contract.FocusOrigin;
import com.voltcanary.aiagent.orchestration.contract.GoalDisposition;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Keeps immutable reviewed execution separate from mutable planning and server-owned success. */
public final class IntentReviewLifecycle {

    private static final int MAX_OUTPUT_POINTER_CHARACTERS = 500;

    private final OrchestrationPorts.Receipts receipts;
    private final ConfirmedInputs inputs;

    public IntentReviewLifecycle(OrchestrationPorts.Receipts receipts) {
        this.receipts = receipts;
        this.inputs = new ConfirmedInputs(receipts);
    }

    public IntentPlans.State attach(
        IntentPlans.State state,
        String stepId,
        Manifest skill,
        OrchestrationPorts.Prepared prepared,
        OrchestrationPorts.Session session
    ) {
        var actual = receipts.inspect(prepared.review(), session);
        if (
            !actual.review().equals(prepared.review()) ||
            (actual.status() != ReviewedPlanStatus.READY &&
                !prepared.alreadyExecuted(actual.status())) ||
            actual.review().actions().isEmpty()
        ) {
            throw reject("REVIEW_NOT_READY");
        }
        var keys = new HashSet<String>();
        for (var output : prepared.outputs()) {
            if (
                !output.reviewId().equals(actual.review().reviewId()) ||
                !actual.review().actions().contains(output.actionId()) ||
                !keys.add(output.key()) ||
                output.pointer() == null ||
                !output.pointer().startsWith("/") ||
                output.pointer().length() > MAX_OUTPUT_POINTER_CHARACTERS
            ) {
                throw reject("OUTPUT_RECEIPT_BINDING_INVALID");
            }
            if (
                skill
                    .outputs()
                    .stream()
                    .noneMatch(
                        item -> item.key().equals(output.key()) && item.type().equals(output.type())
                    )
            ) {
                throw reject("OUTPUT_CONTRACT_MISMATCH");
            }
        }
        var reviews = new HashMap<>(state.reviews());
        reviews.put(stepId, actual.review());
        var outputs = new HashMap<>(state.outputs());
        outputs.put(stepId, prepared.outputs());
        var step = IntentPlans.step(
            state.step(stepId),
            StepStatus.WAITING_CONFIRMATION,
            prepared.review().reviewId().toString(),
            null,
            null
        );
        var next = IntentPlans.replace(state, step, PlanStatus.WAITING_CONFIRMATION, null);
        if (prepared.refinement() != null) {
            next = IntentPlans.outcome(next, stepId, prepared.refinement().outcome());
        }
        var attached = next.revise(
            next.revision(),
            next.status(),
            next.steps(),
            next.goals(),
            next.facts(),
            null,
            new Focus(
                state.focus().deviceRef(),
                state.focus().dashboardRef(),
                step.reviewId(),
                stepId,
                FocusOrigin.ACTIVE_PLAN
            ),
            next.skills(),
            reviews,
            outputs
        );
        // The saved result is its own proof, so the step finishes without another confirmation.
        return prepared.alreadyExecuted(actual.status())
            ? collect(attached, stepId, session)
            : attached;
    }

    public IntentPlans.State collect(
        IntentPlans.State state,
        String stepId,
        OrchestrationPorts.Session session
    ) {
        var review = state.reviews().get(stepId);
        if (review == null) {
            throw reject("REVIEW_BINDING_MISSING");
        }
        var receipt = receipts.inspect(review, session);
        if (!receipt.review().equals(review)) {
            throw reject("REVIEW_CHANGED");
        }
        boolean complete =
            !review.actions().isEmpty() &&
            review
                .actions()
                .stream()
                .allMatch(
                    id ->
                        receipt.actions().containsKey(id) &&
                        receipt.actions().get(id).status() == ActionExecutionStatus.SUCCESS
                );
        boolean uncertain =
            Set.of(ReviewedPlanStatus.RUNNING, ReviewedPlanStatus.UNKNOWN).contains(
                receipt.status()
            ) ||
            review
                .actions()
                .stream()
                .anyMatch(
                    id ->
                        !receipt.actions().containsKey(id) ||
                        Set.of(
                            ActionExecutionStatus.UNKNOWN,
                            ActionExecutionStatus.RUNNING
                        ).contains(receipt.actions().get(id).status())
                );
        StepStatus status = uncertain ? StepStatus.UNKNOWN : StepStatus.FAILED;
        if (complete) {
            status = StepStatus.SUCCEEDED;
        }
        var facts = new ArrayList<>(state.facts());
        String source = state
            .goals()
            .stream()
            .filter(goal -> state.step(stepId).goalIds().contains(goal.goalId()))
            .map(Goal::sourceMessageId)
            .findFirst()
            .orElseThrow(() -> reject("STEP_SOURCE_MISSING"));
        String device = state.focus().deviceRef();
        String dashboard = state.focus().dashboardRef();
        for (var output : state.outputs().getOrDefault(stepId, List.of())) {
            var action = receipt.actions().get(output.actionId());
            if (action == null || action.status() != ActionExecutionStatus.SUCCESS) {
                continue;
            }
            String factId = state.planId() + ":" + stepId + ":" + output.key();
            if (facts.stream().noneMatch(item -> item.fact().factId().equals(factId))) {
                // Current resource access failure is distinct from a failed mutation receipt.
                // Leave the receipt for later explicit reconciliation; never execute again here.
                var confirmed = inputs.fact(output, factId, source, session);
                facts.add(confirmed);
                if (output.resourceKind() == PlanningResourceKind.DEVICE) {
                    device = factId;
                }
                if (output.resourceKind() == PlanningResourceKind.DASHBOARD) {
                    dashboard = factId;
                }
            }
        }
        var old = state.step(stepId);
        var step = IntentPlans.step(
            old,
            status,
            old.reviewId(),
            review.reviewId().toString(),
            complete
                ? null
                : new Diagnostic(
                      "EXECUTION",
                      uncertain ? "RECEIPT_UNKNOWN" : "EXECUTION_FAILED",
                      AssistantMessages.CHECK_THE_SAVED_EXECUTION_RESULT.text(),
                      List.of(),
                      true
                  )
        );
        var next = IntentPlans.replace(state, step, PlanStatus.ACTIVE, null);
        var refreshed = IntentPlanGraph.refresh(next.steps());
        boolean allSucceeded = refreshed
            .stream()
            .filter(
                item -> !Set.of(StepStatus.SUPERSEDED, StepStatus.CANCELLED).contains(item.status())
            )
            .allMatch(item -> item.status() == StepStatus.SUCCEEDED);
        boolean stopped = refreshed
            .stream()
            .anyMatch(item ->
                Set.of(StepStatus.FAILED, StepStatus.UNKNOWN).contains(item.status())
            );
        PlanStatus planStatus = stopped ? PlanStatus.FAILED : PlanStatus.ACTIVE;
        if (state.status() == PlanStatus.CANCELLED) {
            planStatus = PlanStatus.CANCELLED;
        } else if (allSucceeded) {
            planStatus = PlanStatus.SUCCEEDED;
        }
        // Executing a kept version does not carry out requests that were never applied to it.
        var refinement = old.refinementOutcome();
        var unproven = refinement == null ? List.<String>of() : refinement.openGoalIds();
        var goals = next
            .goals()
            .stream()
            .map(goal -> {
                var owners = refreshed
                    .stream()
                    .filter(
                        item ->
                            !(item.status() == StepStatus.SUPERSEDED) &&
                            item.goalIds().contains(goal.goalId())
                    )
                    .toList();
                return goal.disposition() == GoalDisposition.PENDING &&
                    !unproven.contains(goal.goalId()) &&
                    !owners.isEmpty() &&
                    owners.stream().allMatch(item -> item.status() == StepStatus.SUCCEEDED)
                    ? new Goal(
                          goal.goalId(),
                          goal.sourceMessageId(),
                          goal.text(),
                          GoalDisposition.VERIFIED,
                          null
                      )
                    : goal;
            })
            .toList();
        return next.revise(
            next.revision(),
            planStatus,
            refreshed,
            goals,
            facts,
            null,
            new Focus(
                device,
                dashboard,
                step.reviewId(),
                stepId,
                complete ? FocusOrigin.RECENT_RESULT : FocusOrigin.ACTIVE_PLAN
            ),
            next.skills(),
            next.reviews(),
            next.outputs()
        );
    }

    /** Keeps confirmed rows and retries the rest of the same approved group. */
    IntentPlans.State resumeRows(
        IntentPlans.State state,
        String stepId,
        OrchestrationPorts.Session session
    ) {
        receipts.reconcile(state.reviews().get(stepId), session);
        return collect(state, stepId, session);
    }

    public IntentPlans.State reconcile(
        IntentPlans.State state,
        String stepId,
        OrchestrationPorts.Session session
    ) {
        var step = state.step(stepId);
        if (!Set.of(StepStatus.EXECUTING, StepStatus.UNKNOWN).contains(step.status())) {
            throw reject("RECONCILIATION_NOT_REQUIRED");
        }
        var before = receipts.inspect(state.reviews().get(stepId), session);
        // READY after an interrupted execution claim means no durable execution receipt: do not dispatch it.
        if (before.status() == ReviewedPlanStatus.READY) {
            return IntentPlans.replace(
                state,
                IntentPlans.step(
                    step,
                    StepStatus.UNKNOWN,
                    step.reviewId(),
                    step.receiptId(),
                    new Diagnostic(
                        "EXECUTION",
                        "EXECUTION_NOT_DISPATCHED_OR_UNKNOWN",
                        AssistantMessages.CONFIRM_THE_NEW_REVIEW_AFTER_CHECKING_IT.text(),
                        List.of(),
                        false
                    )
                ),
                PlanStatus.FAILED,
                null
            );
        }
        if (before.status() == ReviewedPlanStatus.UNKNOWN) {
            receipts.reconcile(state.reviews().get(stepId), session);
        }
        return collect(state, stepId, session);
    }
}
