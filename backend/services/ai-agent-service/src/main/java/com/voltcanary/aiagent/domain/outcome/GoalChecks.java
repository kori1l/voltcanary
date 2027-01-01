package com.voltcanary.aiagent.domain.outcome;

import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.GoalDisposition;
import java.util.HashSet;
import java.util.function.Consumer;

/**
 * Coverage of recorded goals. This proves that no retained goal was dropped, not that the goal text was
 * interpreted correctly.
 */
final class GoalChecks {

    private GoalChecks() {}

    static void verify(VerificationInput input, Consumer<VerificationFailure> failures) {
        var mandatory = new HashSet<String>();
        var live = new HashSet<String>();
        for (var goal : input.goals()) {
            if (!fromUser(goal.sourceMessageId(), input)) {
                failures.accept(
                    VerificationFailure.goal(VerificationCheck.GOAL_GROUNDED, goal.goalId())
                );
            }
            if (released(goal, input)) {
                continue;
            }
            live.add(goal.goalId());
            // A verified goal may stay on an amended step, but needs no new evidence.
            if (goal.disposition() != GoalDisposition.VERIFIED) {
                mandatory.add(goal.goalId());
            }
        }
        var served = new HashSet<String>();
        for (var expected : input.outcomes()) {
            served.addAll(expected.goalIds());
        }
        for (String goalId : mandatory) {
            if (!served.contains(goalId)) {
                failures.accept(VerificationFailure.goal(VerificationCheck.GOAL_COVERED, goalId));
            }
        }
        for (String goalId : served) {
            if (!live.contains(goalId)) {
                failures.accept(
                    VerificationFailure.goal(VerificationCheck.OUTCOME_GOAL_LIVE, goalId)
                );
            }
        }
    }

    /** Only a user message can release a goal. */
    private static boolean released(AssistantProtocol.Goal goal, VerificationInput input) {
        return switch (goal.disposition()) {
            case VERIFIED -> false;
            case SUPERSEDED -> fromUser(goal.supersededByMessageId(), input);
            case PENDING -> input
                .deferrals()
                .stream()
                .anyMatch(
                    deferral ->
                        goal.goalId().equals(deferral.goalId()) &&
                        fromUser(deferral.approvedByMessageId(), input)
                );
        };
    }

    private static boolean fromUser(String messageId, VerificationInput input) {
        return messageId != null && input.userMessageIds().contains(messageId);
    }
}
