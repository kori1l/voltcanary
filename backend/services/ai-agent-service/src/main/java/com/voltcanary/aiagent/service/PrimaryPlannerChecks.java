package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.orchestration.contract.GoalDisposition;
import com.voltcanary.aiagent.orchestration.contract.PlannerDecision;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.routing.ModelProposalRejected;
import java.util.LinkedHashSet;
import java.util.Set;

/** Structural routing checks only; interpreting the user's request remains the planner's responsibility. */
public final class PrimaryPlannerChecks {

    private PrimaryPlannerChecks() {}

    public static void validate(IntentPlans.ModelInput input, JsonNode proposal) {
        var decision = PlannerDecision.recognized(proposal.path("decision").asText()).orElse(null);
        if (decision == PlannerDecision.PLAN || decision == PlannerDecision.AMEND) {
            validateGoals(input, proposal);
        }
        if (decision == PlannerDecision.ASK) {
            for (var field : proposal.at("/question/missingFields")) {
                if (!Set.of("intent", "target").contains(field.asText())) {
                    reject(
                        proposal,
                        "PLANNER_QUESTION_OUTSIDE_ROUTING_SCOPE",
                        "Ask only intent/target routing questions. Select the known workflow; its skill handles domain parameters using the exact message and history."
                    );
                }
            }
        }
        if (decision != PlannerDecision.CONTINUE) return;
        var target = input
            .state()
            .steps()
            .stream()
            .filter(step -> step.stepId().equals(proposal.path("targetStepId").asText()))
            .findFirst();
        if (
            target.isEmpty() ||
            !Set.of(
                StepStatus.READY,
                StepStatus.WAITING_INPUT,
                StepStatus.WAITING_CONFIRMATION
            ).contains(target.get().status())
        ) {
            reject(
                proposal,
                "PLANNER_CONTINUE_TARGET_INVALID",
                "Use an actual continuable step; replace a failed step through AMEND."
            );
        }
        var step = target.orElseThrow();
        if (
            step.status() == StepStatus.WAITING_CONFIRMATION &&
            DashboardSkillContract.supports(step.intentId())
        ) {
            reject(
                proposal,
                "PLANNER_ACCEPTED_DASHBOARD_REQUIRES_AMEND",
                "This dashboard already has a prepared review. A new change must AMEND to the requiredIntent in its dashboard-review choice, preserving pending goals. Do not CONTINUE its old generation step. Execution needs the separate confirmation control."
            );
        }
    }

    private static void validateGoals(IntentPlans.ModelInput input, JsonNode proposal) {
        var available = new LinkedHashSet<String>();
        input
            .state()
            .goals()
            .stream()
            .filter(goal -> !(goal.disposition() == GoalDisposition.SUPERSEDED))
            .forEach(goal -> available.add(goal.goalId()));
        proposal.path("supersedesGoalIds").forEach(goal -> available.remove(goal.asText()));
        proposal.path("proposedGoals").forEach(goal -> available.add(goal.path("goalId").asText()));
        for (var step : proposal.path("steps")) {
            var unknown = new LinkedHashSet<String>();
            for (var goal : step.path("goalIds")) {
                if (!available.contains(goal.asText())) unknown.add(goal.asText());
            }
            if (step.path("goalIds").isEmpty() || !unknown.isEmpty()) {
                reject(
                    proposal,
                    "STEP_GOAL_MISSING",
                    "Step " +
                        step.path("stepId").asText() +
                        " has unknown goalIds " +
                        unknown +
                        ". Available retained and proposed goalIds are " +
                        available +
                        ". Assign at least one exact available goal ID to each step. Declare a new goal in proposedGoals before referencing it."
                );
            }
        }
    }

    private static void reject(JsonNode proposal, String code, String instruction) {
        throw new ModelProposalRejected(proposal, code + ": " + instruction);
    }
}
