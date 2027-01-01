package com.voltcanary.aiagent.orchestration.plan;

import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.conflict;
import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.reject;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.BindingFactRef;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.BindingStepOutput;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Goal;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Manifest;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.PlannerResponse;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.StepState;
import com.voltcanary.aiagent.orchestration.contract.FocusOrigin;
import com.voltcanary.aiagent.orchestration.contract.GoalDisposition;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.PlannerDecision;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/** Typed graph validation only. No user-language interpretation or external I/O. */
@RequiredArgsConstructor
public final class IntentPlanGraph {

    private final SkillRegistry registry;
    private final ProtocolValidator validator;
    private final ObjectMapper mapper;

    public IntentPlans.State apply(
        IntentPlans.State state,
        PlannerResponse proposal,
        Set<String> sourceMessages,
        String currentMessageId,
        boolean newUserTurn,
        Set<String> authorized,
        Set<String> capabilities
    ) {
        registry.validatePlanner(mapper.valueToTree(proposal), authorized, capabilities);
        if (!Set.of(PlannerDecision.PLAN, PlannerDecision.AMEND).contains(proposal.decision())) {
            throw reject("GRAPH_DECISION_REQUIRED");
        }
        if (proposal.decision() == PlannerDecision.PLAN && !state.steps().isEmpty()) {
            throw conflict("EXISTING_PLAN_REQUIRES_AMEND");
        }
        if (proposal.decision() == PlannerDecision.AMEND && !newUserTurn) {
            throw reject("REPAIR_CANNOT_SUPERSEDE");
        }
        var steps = new ArrayList<>(state.steps());
        var reviews = new HashMap<>(state.reviews());
        var skills = new HashMap<>(state.skills());
        var goals = goals(state, proposal, sourceMessages, currentMessageId);
        var superseded = supersededSteps(state, proposal);
        steps.replaceAll(step -> {
            if (!superseded.contains(step.stepId())) {
                return step;
            }
            reviews.remove(step.stepId());
            return IntentPlans.step(step, StepStatus.SUPERSEDED, null, step.receiptId(), null);
        });
        addSteps(steps, skills, proposal, authorized, capabilities);
        var focus = state.focus();
        if (focus.stepId() != null && superseded.contains(focus.stepId())) {
            focus = new AssistantProtocol.Focus(
                focus.deviceRef(),
                focus.dashboardRef(),
                focus.reviewId(),
                null,
                FocusOrigin.ACTIVE_PLAN
            );
        }
        var result = state.revise(
            state.revision(),
            PlanStatus.ACTIVE,
            steps,
            goals,
            state.facts(),
            null,
            focus,
            skills,
            reviews,
            state.outputs()
        );
        validate(result, authorized, capabilities);
        result = result.revise(
            result.revision(),
            PlanStatus.ACTIVE,
            refresh(result.steps()),
            goals,
            result.facts(),
            null,
            result.focus(),
            skills,
            reviews,
            result.outputs()
        );
        validateWire(result);
        return result;
    }

    /** Adds the goals of the current message and retires the ones it replaces. */
    private static List<Goal> goals(
        IntentPlans.State state,
        PlannerResponse proposal,
        Set<String> sourceMessages,
        String currentMessageId
    ) {
        var goals = new ArrayList<>(state.goals());
        var goalIds = new HashSet<String>();
        for (var goal : goals) {
            goalIds.add(goal.goalId());
        }
        for (var goal : proposal.proposedGoals()) {
            if (
                !currentMessageId.equals(goal.sourceMessageId()) ||
                !sourceMessages.contains(goal.sourceMessageId()) ||
                !goalIds.add(goal.goalId())
            ) {
                throw reject("GOAL_PROVENANCE_OR_ID");
            }
            goals.add(
                new Goal(
                    goal.goalId(),
                    goal.sourceMessageId(),
                    goal.text(),
                    GoalDisposition.PENDING,
                    null
                )
            );
        }
        var supersededGoals = new HashSet<>(proposal.supersedesGoalIds());
        if (
            supersededGoals.size() != proposal.supersedesGoalIds().size() ||
            !goalIds.containsAll(supersededGoals)
        ) {
            throw reject("UNKNOWN_SUPERSEDED_GOAL");
        }
        goals.replaceAll(goal -> {
            if (!supersededGoals.contains(goal.goalId())) {
                return goal;
            }
            if (!(goal.disposition() == GoalDisposition.PENDING)) {
                throw reject("COMPLETED_GOAL_IMMUTABLE");
            }
            return new Goal(
                goal.goalId(),
                goal.sourceMessageId(),
                goal.text(),
                GoalDisposition.SUPERSEDED,
                currentMessageId
            );
        });
        return goals;
    }

    private static Set<String> supersededSteps(IntentPlans.State state, PlannerResponse proposal) {
        var superseded = new HashSet<>(proposal.supersedesStepIds());
        if (superseded.size() != proposal.supersedesStepIds().size()) {
            throw reject("DUPLICATE_SUPERSESSION");
        }
        for (String id : superseded) {
            var existing = state.step(id);
            if (performed(state, existing)) {
                throw GraphRejection.PERFORMED_STEP_IMMUTABLE.rejected();
            }
        }
        // Every affected downstream pending review is invalidated, but actual receipts are never erased.
        var dependencies = new LinkedHashMap<String, List<String>>();
        state.steps().forEach(step -> dependencies.put(step.stepId(), step.dependsOn()));
        var affected = supersessionClosure(superseded, dependencies);
        for (var step : state.steps()) {
            if (affected.contains(step.stepId()) && !superseded.contains(step.stepId())) {
                if (performed(state, step)) {
                    throw GraphRejection.PERFORMED_DEPENDENT_IMMUTABLE.rejected();
                }
            }
        }
        superseded.addAll(affected);
        return superseded;
    }

    private void addSteps(
        List<StepState> steps,
        Map<String, IntentPlans.Skill> skills,
        PlannerResponse proposal,
        Set<String> authorized,
        Set<String> capabilities
    ) {
        var ids = new HashSet<String>();
        for (var step : steps) {
            ids.add(step.stepId());
        }
        for (var step : proposal.steps()) {
            if (!ids.add(step.stepId())) {
                throw reject("DUPLICATE_STEP_ID");
            }
            Manifest manifest = registry.manifest(step.intentId(), authorized, capabilities);
            skills.put(
                step.stepId(),
                new IntentPlans.Skill(
                    manifest.skillId(),
                    manifest.skillVersion(),
                    manifest.instructions().digest()
                )
            );
            steps.add(
                new StepState(
                    step.stepId(),
                    step.intentId(),
                    manifest.skillVersion(),
                    AssistantProtocol.VERSION,
                    IntentPlans.INITIAL_REVISION,
                    step.dependsOn(),
                    step.inputs(),
                    step.goalIds(),
                    StepStatus.BLOCKED,
                    null,
                    null,
                    null
                )
            );
        }
    }

    /**
     * A failed step can still hold successful actions. Their facts come from its receipt, so the step
     * stays in history like any other executed step.
     */
    public static boolean performed(IntentPlans.State state, StepState step) {
        return (
            step.status().hasImmutableExecution() ||
            (step.receiptId() != null &&
                state
                    .facts()
                    .stream()
                    .anyMatch(
                        fact ->
                            fact.output() != null &&
                            step.receiptId().equals(String.valueOf(fact.output().reviewId()))
                    ))
        );
    }

    public static Set<String> supersessionClosure(
        Set<String> roots,
        Map<String, List<String>> dependencies
    ) {
        var affected = new LinkedHashSet<>(roots);
        boolean changed;
        do {
            changed = false;
            for (var step : dependencies.entrySet()) {
                if (step.getValue().stream().anyMatch(affected::contains)) {
                    changed |= affected.add(step.getKey());
                }
            }
        } while (changed);
        return affected;
    }

    public void validate(
        IntentPlans.State state,
        Set<String> authorized,
        Set<String> capabilities
    ) {
        if (
            state.steps().size() > AssistantProtocol.MAX_PLAN_STEPS ||
            state.goals().size() > AssistantProtocol.MAX_PLAN_GOALS
        ) {
            throw reject("PLAN_SIZE_LIMIT");
        }
        var indexed = new LinkedHashMap<String, StepState>();
        var manifests = new HashMap<String, Manifest>();
        for (var step : state.steps()) {
            if (indexed.putIfAbsent(step.stepId(), step) != null) {
                throw reject("DUPLICATE_STEP_ID");
            }
            manifests.put(step.stepId(), manifest(state, step, authorized, capabilities));
        }
        Set<String> liveGoals = state
            .goals()
            .stream()
            .filter(goal -> !(goal.disposition() == GoalDisposition.SUPERSEDED))
            .map(Goal::goalId)
            .collect(Collectors.toSet());
        for (var step : state.steps()) {
            if (step.status() == StepStatus.SUPERSEDED) {
                continue;
            }
            validateDependencies(step, indexed, liveGoals);
            validateInputs(step, state, indexed, manifests);
        }
        var visited = new HashSet<String>();
        for (String id : indexed.keySet()) {
            visit(id, indexed, visited, new HashSet<>());
        }
        requireCoverage(state);
    }

    private Manifest manifest(
        IntentPlans.State state,
        StepState step,
        Set<String> authorized,
        Set<String> capabilities
    ) {
        var skill = state.skills().get(step.stepId());
        if (skill == null) {
            throw reject("SKILL_BINDING_MISSING");
        }
        var manifest = registry.require(
            step.intentId(),
            skill.skillId(),
            skill.version(),
            authorized,
            capabilities
        );
        if (!skill.digest().equals(manifest.instructions().digest())) {
            throw reject("SKILL_DIGEST_CHANGED");
        }
        return manifest;
    }

    private static void validateDependencies(
        StepState step,
        Map<String, StepState> indexed,
        Set<String> liveGoals
    ) {
        if (step.goalIds().isEmpty() || !liveGoals.containsAll(step.goalIds())) {
            throw GraphRejection.STEP_GOAL_MISSING.rejected();
        }
        if (new HashSet<>(step.dependsOn()).size() != step.dependsOn().size()) {
            throw reject("DUPLICATE_DEPENDENCY");
        }
        for (String dep : step.dependsOn()) {
            if (!indexed.containsKey(dep) || indexed.get(dep).status() == StepStatus.SUPERSEDED) {
                throw GraphRejection.DEPENDENCY_UNAVAILABLE.rejected();
            }
        }
    }

    /** Every bound input must exist in the skill and have the type of the value that it reads. */
    private static void validateInputs(
        StepState step,
        IntentPlans.State state,
        Map<String, StepState> indexed,
        Map<String, Manifest> manifests
    ) {
        var fields = new HashSet<String>();
        for (var input : step.inputs()) {
            if (!fields.add(input.field())) {
                throw reject("DUPLICATE_INPUT");
            }
            var rule = manifests
                .get(step.stepId())
                .parameterRules()
                .stream()
                .filter(item -> item.field().equals(input.field()))
                .findFirst()
                .orElseThrow(() -> reject("UNKNOWN_INPUT_FIELD"));
            if (input.binding() instanceof BindingStepOutput output) {
                if (
                    !indexed.containsKey(output.stepId()) ||
                    !reachable(step.stepId(), output.stepId(), indexed, new HashSet<>())
                ) {
                    throw reject("OUTPUT_WITHOUT_DEPENDENCY");
                }
                var spec = manifests
                    .get(output.stepId())
                    .outputs()
                    .stream()
                    .filter(item -> item.key().equals(output.outputKey()))
                    .findFirst()
                    .orElseThrow(() -> GraphRejection.UNKNOWN_OUTPUT_KEY.rejected());
                if (!rule.type().equals(spec.type())) {
                    throw GraphRejection.BINDING_TYPE_MISMATCH.rejected();
                }
            } else if (input.binding() instanceof BindingFactRef fact) {
                var value = state
                    .facts()
                    .stream()
                    .filter(item -> item.fact().factId().equals(fact.factId()))
                    .findFirst()
                    .orElseThrow(() -> GraphRejection.UNKNOWN_FACT.rejected());
                if (!rule.type().equals(value.type())) {
                    throw GraphRejection.BINDING_TYPE_MISMATCH.rejected();
                }
            }
        }
    }

    private static void requireCoverage(IntentPlans.State state) {
        // Omitting a retained requirement is not implicit permission to delete it.
        Set<String> covered = state
            .steps()
            .stream()
            .filter(
                step -> !Set.of(StepStatus.SUPERSEDED, StepStatus.CANCELLED).contains(step.status())
            )
            .flatMap(step -> step.goalIds().stream())
            .collect(Collectors.toSet());
        for (var goal : state.goals()) {
            if (goal.disposition() == GoalDisposition.PENDING && !covered.contains(goal.goalId())) {
                throw GraphRejection.UNCOVERED_RETAINED_GOAL.rejected();
            }
        }
    }

    public static List<StepState> refresh(List<StepState> steps) {
        return steps
            .stream()
            .map(step -> {
                if (!Set.of(StepStatus.BLOCKED, StepStatus.READY).contains(step.status())) {
                    return step;
                }
                boolean ready = step
                    .dependsOn()
                    .stream()
                    .allMatch(id ->
                        steps
                            .stream()
                            .anyMatch(
                                dep ->
                                    dep.stepId().equals(id) && dep.status() == StepStatus.SUCCEEDED
                            )
                    );
                StepStatus status = ready ? StepStatus.READY : StepStatus.BLOCKED;
                return step.status() == status
                    ? step
                    : IntentPlans.step(
                          step,
                          status,
                          step.reviewId(),
                          step.receiptId(),
                          step.diagnostic()
                      );
            })
            .toList();
    }

    public void validateWire(IntentPlans.State state) {
        if (state.wire() != null) {
            validator.validate("planState", mapper.valueToTree(state.wire()));
        }
    }

    public Manifest skill(
        IntentPlans.State state,
        String stepId,
        Set<String> authorized,
        Set<String> capabilities
    ) {
        var step = state.step(stepId);
        var binding = state.skills().get(stepId);
        return registry.require(
            step.intentId(),
            binding.skillId(),
            binding.version(),
            authorized,
            capabilities
        );
    }

    public void validateStepResponse(AssistantProtocol.StepResponse response) {
        validator.validate("stepResponse", mapper.valueToTree(response));
    }

    public void validateCommand(
        Manifest skill,
        AssistantProtocol.Command command,
        Set<String> authorized,
        Set<String> capabilities
    ) {
        registry.validateCommand(
            skill.intentId(),
            mapper.valueToTree(command),
            authorized,
            capabilities
        );
    }

    private static void visit(
        String id,
        Map<String, StepState> steps,
        Set<String> visited,
        Set<String> active
    ) {
        if (visited.contains(id)) {
            return;
        }
        if (!active.add(id)) {
            throw GraphRejection.DEPENDENCY_CYCLE.rejected();
        }
        for (String dep : steps.get(id).dependsOn()) {
            if (!steps.containsKey(dep)) {
                throw reject("UNKNOWN_DEPENDENCY");
            }
            visit(dep, steps, visited, active);
        }
        active.remove(id);
        visited.add(id);
    }

    private static boolean reachable(
        String from,
        String to,
        Map<String, StepState> steps,
        Set<String> seen
    ) {
        if (!seen.add(from)) {
            return false;
        }
        var source = steps.get(from);
        return (
            source != null &&
            (source.dependsOn().contains(to) ||
                source
                    .dependsOn()
                    .stream()
                    .anyMatch(id -> reachable(id, to, steps, seen)))
        );
    }
}
