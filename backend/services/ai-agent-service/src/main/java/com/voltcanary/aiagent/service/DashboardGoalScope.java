package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.domain.GoalDisposition;
import com.voltcanary.aiagent.domain.outcome.RetainedGoal;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Durable goals of the dashboard step being prepared. A goal is settled once an accepted preparation
 * proved it, although it stays pending in the plan until the user confirms the review.
 */
record DashboardGoalScope(
    List<AssistantProtocol.Goal> goals,
    Set<String> settledIds,
    Set<String> userMessageIds
) {
    DashboardGoalScope {
        goals = List.copyOf(goals);
        settledIds = Set.copyOf(settledIds);
        userMessageIds = Set.copyOf(userMessageIds);
    }

    static DashboardGoalScope of(
        IntentPlans.State state,
        String stepId,
        Set<String> userMessageIds
    ) {
        var step = state.step(stepId);
        // A replacement step carries the goals of the step it supersedes, so earlier proofs count.
        var settled = state
            .steps()
            .stream()
            .map(AssistantProtocol.StepState::refinementOutcome)
            .filter(Objects::nonNull)
            .flatMap(outcome -> outcome.settledGoalIds().stream())
            .filter(step.goalIds()::contains)
            .collect(Collectors.toSet());
        return new DashboardGoalScope(
            state
                .goals()
                .stream()
                .filter(goal -> step.goalIds().contains(goal.goalId()))
                .toList(),
            settled,
            userMessageIds
        );
    }

    /** Goals that this preparation must serve. */
    List<AssistantProtocol.Goal> open() {
        return goals
            .stream()
            .filter(
                goal ->
                    goal.disposition() == GoalDisposition.PENDING &&
                    !settledIds.contains(goal.goalId())
            )
            .toList();
    }

    Set<String> openIds() {
        return open()
            .stream()
            .map(AssistantProtocol.Goal::goalId)
            .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** With several open goals each operation must say which of them it serves. */
    boolean needsBinding() {
        return open().size() > 1;
    }

    /** Goals served by operations that name none: the only open goal, or every live one. */
    Set<String> implied() {
        var open = openIds();
        if (!open.isEmpty()) {
            return open;
        }
        return goals
            .stream()
            .filter(goal -> goal.disposition() != GoalDisposition.SUPERSEDED)
            .map(AssistantProtocol.Goal::goalId)
            .collect(Collectors.toSet());
    }

    /** Goals for the verifier: an already settled one needs no new evidence. */
    List<RetainedGoal> evidence() {
        return goals
            .stream()
            .map(goal ->
                new RetainedGoal(
                    goal.goalId(),
                    goal.sourceMessageId(),
                    settledIds.contains(goal.goalId()) &&
                        goal.disposition() == GoalDisposition.PENDING
                        ? GoalDisposition.VERIFIED
                        : goal.disposition(),
                    goal.supersededByMessageId()
                )
            )
            .toList();
    }

    /** Settled goals after a preparation that served every open goal. */
    Set<String> allSettled() {
        var result = new HashSet<>(settledIds);
        result.addAll(openIds());
        return result;
    }
}
