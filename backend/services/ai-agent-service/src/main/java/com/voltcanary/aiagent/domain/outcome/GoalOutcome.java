package com.voltcanary.aiagent.domain.outcome;

import java.util.Objects;
import java.util.Set;

/** One expected fact and the retained goals that asked for it. */
public record GoalOutcome(Set<String> goalIds, ExpectedOutcome outcome) {
    public GoalOutcome {
        goalIds = Set.copyOf(goalIds);
        Objects.requireNonNull(outcome, "Expected outcome is required");
        if (goalIds.isEmpty()) {
            throw new IllegalArgumentException("An expected outcome must serve a goal");
        }
    }
}
