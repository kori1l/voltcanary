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
            validateSupersession(input, proposal);
            validateDependencies(input, proposal);
            validateFacts(input, proposal);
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
        if (decision != PlannerDecision.CONTINUE) {
            return;
        }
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
                if (!available.contains(goal.asText())) {
                    unknown.add(goal.asText());
                }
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

    private static void validateSupersession(IntentPlans.ModelInput input, JsonNode proposal) {
        for (var id : proposal.path("supersedesStepIds")) {
            var step = input
                .state()
                .steps()
                .stream()
                .filter(existing -> existing.stepId().equals(id.asText()))
                .findFirst();
            if (step.isPresent() && step.get().status().hasImmutableExecution()) {
                reject(
                    proposal,
                    "PERFORMED_STEP_IMMUTABLE",
                    "Retain executed step " +
                        id.asText() +
                        " and its receipt. " +
                        "Add a new step for the requested change through AMEND with supersedesStepIds=[]. " +
                        "The new step may depend on that retained producer; do not replace its completed execution."
                );
            }
        }
    }

    private static void validateDependencies(IntentPlans.ModelInput input, JsonNode proposal) {
        var available = new LinkedHashSet<String>();
        var replaced = new LinkedHashSet<String>();
        proposal.path("supersedesStepIds").forEach(id -> replaced.add(id.asText()));
        input
            .state()
            .steps()
            .stream()
            .filter(
                step -> step.status() != StepStatus.SUPERSEDED && !replaced.contains(step.stepId())
            )
            .forEach(step -> available.add(step.stepId()));
        proposal.path("steps").forEach(step -> available.add(step.path("stepId").asText()));
        for (var step : proposal.path("steps")) {
            var unavailable = new LinkedHashSet<String>();
            for (var dependency : step.path("dependsOn")) {
                if (!available.contains(dependency.asText())) {
                    unavailable.add(dependency.asText());
                }
            }
            if (!unavailable.isEmpty()) {
                reject(
                    proposal,
                    "DEPENDENCY_UNAVAILABLE",
                    "Step " +
                        step.path("stepId").asText() +
                        " has unavailable dependencies " +
                        unavailable +
                        ". Available retained/proposed step IDs are " +
                        available +
                        ". For a single workflow on an existing device use dependsOn=[]. " +
                        "Device/resource refs, UUIDs, loader IDs and intent names are not predecessor step IDs. " +
                        "If the requested existing device has no resourceChoices ref, dispatch its domain skill with inputs=[]; " +
                        "the skill can resolve it through workflow.context. Never invent a device creation prerequisite."
                );
            }
        }
    }

    private static void validateFacts(IntentPlans.ModelInput input, JsonNode proposal) {
        var available = new LinkedHashSet<String>();
        input
            .state()
            .facts()
            .forEach(item -> available.add(item.fact().factId()));
        for (var step : proposal.path("steps")) {
            for (var parameter : step.path("inputs")) {
                var binding = parameter.path("binding");
                if (
                    "fact_ref".equals(binding.path("kind").asText()) &&
                    !available.contains(binding.path("factId").asText())
                ) {
                    reject(
                        proposal,
                        "UNKNOWN_FACT",
                        "Unavailable factId " +
                            binding.path("factId").asText() +
                            ". Exact available facts[].factId values: " +
                            available +
                            ". A device UUID or label is not a receipt-backed fact. With no offered resource ref, dispatch the domain skill with inputs=[] and load workflow.context there; never invent a fact_ref."
                    );
                }
            }
        }
    }

    private static void reject(JsonNode proposal, String code, String instruction) {
        throw new ModelProposalRejected(proposal, code + ": " + instruction);
    }
}
