package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.orchestration.contract.GoalDisposition;
import com.voltcanary.aiagent.orchestration.contract.PlannerDecision;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import com.voltcanary.aiagent.orchestration.plan.GraphRejection;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanGraph;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.routing.ModelProposalRejected;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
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
            validateRetainedGoals(input, proposal);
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
                    GraphRejection.STEP_GOAL_MISSING,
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
        var state = input.state();
        var performed = new LinkedHashSet<String>();
        state
            .steps()
            .stream()
            .filter(step -> IntentPlanGraph.performed(state, step))
            .forEach(step -> performed.add(step.stepId()));
        for (var id : proposal.path("supersedesStepIds")) {
            if (performed.contains(id.asText())) {
                reject(
                    proposal,
                    GraphRejection.PERFORMED_STEP_IMMUTABLE,
                    "Retain executed step " +
                        id.asText() +
                        " and its receipt. " +
                        "Add a new step for the requested change through AMEND with supersedesStepIds=[]. " +
                        "The new step may depend on that retained producer; do not replace its completed execution."
                );
            }
            var dependents = invalidated(input, Set.of(id.asText()));
            dependents.retainAll(performed);
            if (!dependents.isEmpty()) {
                reject(
                    proposal,
                    GraphRejection.PERFORMED_DEPENDENT_IMMUTABLE,
                    "Replacing step " +
                        id.asText() +
                        " would invalidate executed dependent steps " +
                        dependents +
                        ". Retain " +
                        id.asText() +
                        " and add a new step for the requested change."
                );
            }
        }
    }

    private static void validateDependencies(IntentPlans.ModelInput input, JsonNode proposal) {
        var replaced = invalidated(input, replacedSteps(proposal));
        var available = new LinkedHashSet<String>();
        var suggested = new LinkedHashSet<String>();
        for (var step : input.state().steps()) {
            if (step.status() == StepStatus.SUPERSEDED || replaced.contains(step.stepId())) {
                continue;
            }
            available.add(step.stepId());
            // The graph admits these producers, but a step that waits for them can never start.
            if (step.status() != StepStatus.FAILED && step.status() != StepStatus.CANCELLED) {
                suggested.add(step.stepId());
            }
        }
        var proposed = new LinkedHashMap<String, List<String>>();
        for (var step : proposal.path("steps")) {
            var dependencies = new ArrayList<String>();
            step.path("dependsOn").forEach(dependency -> dependencies.add(dependency.asText()));
            proposed.put(step.path("stepId").asText(), dependencies);
        }
        available.addAll(proposed.keySet());
        suggested.addAll(proposed.keySet());
        proposed.forEach((step, dependencies) -> {
            var unavailable = new LinkedHashSet<>(dependencies);
            unavailable.removeAll(available);
            if (unavailable.isEmpty()) {
                return;
            }
            var superseded = new LinkedHashSet<>(unavailable);
            superseded.retainAll(replaced);
            var offered = new LinkedHashSet<>(suggested);
            offered.remove(step);
            reject(
                proposal,
                GraphRejection.DEPENDENCY_UNAVAILABLE,
                "Step " +
                    step +
                    " has unavailable dependencies " +
                    unavailable +
                    (superseded.isEmpty()
                        ? ""
                        : ". This amendment itself replaces or invalidates " + superseded) +
                    ". Available retained/proposed step IDs are " +
                    offered +
                    ". For a single workflow on an existing device use dependsOn=[]. " +
                    "Device/resource refs, UUIDs, loader IDs and intent names are not predecessor step IDs. " +
                    "If the requested existing device has no resourceChoices ref, dispatch its domain skill with inputs=[]; " +
                    "the skill can resolve it through workflow.context. Never invent a device creation prerequisite."
            );
        });
        var cycle = cycle(proposed);
        if (!cycle.isEmpty()) {
            reject(
                proposal,
                GraphRejection.DEPENDENCY_CYCLE,
                "Steps form a dependency cycle " +
                    String.join(" -> ", cycle) +
                    ". Remove one of these dependencies or step_output bindings. " +
                    "A step never depends on itself, directly or through another step."
            );
        }
    }

    /** The server checks coverage across retained and proposed steps before it admits the graph. */
    private static void validateRetainedGoals(IntentPlans.ModelInput input, JsonNode proposal) {
        var pending = new LinkedHashSet<String>();
        input
            .state()
            .goals()
            .stream()
            .filter(goal -> goal.disposition() == GoalDisposition.PENDING)
            .forEach(goal -> pending.add(goal.goalId()));
        proposal.path("proposedGoals").forEach(goal -> pending.add(goal.path("goalId").asText()));
        proposal.path("supersedesGoalIds").forEach(goal -> pending.remove(goal.asText()));
        var replaced = invalidated(input, replacedSteps(proposal));
        var losing = new LinkedHashSet<String>();
        for (var step : input.state().steps()) {
            if (replaced.contains(step.stepId())) {
                if (step.goalIds().stream().anyMatch(pending::contains)) {
                    losing.add(step.stepId());
                }
            } else if (
                step.status() != StepStatus.SUPERSEDED && step.status() != StepStatus.CANCELLED
            ) {
                pending.removeAll(step.goalIds());
            }
        }
        for (var step : proposal.path("steps")) {
            step.path("goalIds").forEach(goal -> pending.remove(goal.asText()));
        }
        if (!pending.isEmpty()) {
            reject(
                proposal,
                GraphRejection.UNCOVERED_RETAINED_GOAL,
                "Pending goalIds " +
                    pending +
                    " have no step after this change. Replaced steps with pending goals are " +
                    losing +
                    ". Add each exact goalId to the goalIds of a proposed step. " +
                    "Use supersedesGoalIds only for a goal that the user withdrew."
            );
        }
    }

    private static Set<String> replacedSteps(JsonNode proposal) {
        var replaced = new LinkedHashSet<String>();
        proposal.path("supersedesStepIds").forEach(id -> replaced.add(id.asText()));
        return replaced;
    }

    /** The replaced steps together with every step that depends on them. */
    private static Set<String> invalidated(IntentPlans.ModelInput input, Set<String> replaced) {
        var dependencies = new LinkedHashMap<String, List<String>>();
        input
            .state()
            .steps()
            .forEach(step -> dependencies.put(step.stepId(), step.dependsOn()));
        return IntentPlanGraph.supersessionClosure(replaced, dependencies);
    }

    /** Existing steps cannot name a proposed step, so every new cycle lies inside the proposal. */
    private static List<String> cycle(Map<String, List<String>> proposed) {
        var finished = new LinkedHashSet<String>();
        for (String step : proposed.keySet()) {
            var found = cycle(step, proposed, new ArrayList<>(), finished);
            if (!found.isEmpty()) {
                return found;
            }
        }
        return List.of();
    }

    private static List<String> cycle(
        String step,
        Map<String, List<String>> proposed,
        List<String> path,
        Set<String> finished
    ) {
        int repeated = path.indexOf(step);
        path.add(step);
        if (repeated >= 0) {
            return List.copyOf(path.subList(repeated, path.size()));
        }
        if (!finished.contains(step)) {
            for (String dependency : proposed.getOrDefault(step, List.of())) {
                var found = cycle(dependency, proposed, path, finished);
                if (!found.isEmpty()) {
                    return found;
                }
            }
            finished.add(step);
        }
        path.removeLast();
        return List.of();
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
                        GraphRejection.UNKNOWN_FACT,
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

    private static void reject(JsonNode proposal, GraphRejection reason, String instruction) {
        reject(proposal, reason.name(), instruction);
    }

    private static void reject(JsonNode proposal, String code, String instruction) {
        throw new ModelProposalRejected(proposal, code + ": " + instruction);
    }
}
