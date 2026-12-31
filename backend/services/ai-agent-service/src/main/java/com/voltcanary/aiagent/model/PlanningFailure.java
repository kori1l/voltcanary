package com.voltcanary.aiagent.model;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** Stable diagnostic codes. Presentation text must never determine plan state. */
public enum PlanningFailure {
    PROVIDER_FAILED,
    MODEL_OUTPUT_LIMIT,
    PREPARATION_FAILED;

    public static Optional<PlanningFailure> fromNotes(List<String> notes) {
        return Arrays.stream(values())
            .filter(value -> notes.contains(value.name()))
            .findFirst();
    }

    public AgentPlan mark(AgentPlan plan) {
        return new AgentPlan(
            plan.id(),
            plan.userId(),
            plan.userMessage(),
            plan.summary(),
            plan.explanation(),
            Stream.concat(plan.safetyNotes().stream(), Stream.of(name())).distinct().toList(),
            plan.actions(),
            plan.createdAt(),
            plan.providerType(),
            plan.providerName(),
            plan.modelId(),
            plan.providerId(),
            plan.modelConfigId(),
            plan.fallbackUsed(),
            plan.clarification()
        );
    }
}
