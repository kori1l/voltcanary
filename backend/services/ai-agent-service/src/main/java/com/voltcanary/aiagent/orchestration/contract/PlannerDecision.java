package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;
import java.util.Arrays;
import java.util.Optional;

/** Canonical planner decision, independent of step outcomes and orchestration lifecycle. */
public enum PlannerDecision {
    PLAN,
    AMEND,
    CONTINUE,
    ASK,
    GREETING,
    TARGET_UNRESOLVED,
    UNSUPPORTED;

    /** Recognize untrusted diagnostic metadata without replacing mandatory schema admission. */
    public static Optional<PlannerDecision> recognized(String value) {
        return Arrays.stream(values())
            .filter(decision -> decision.name().equals(value))
            .findFirst();
    }

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static PlannerDecision fromWire(String value) {
        return valueOf(value);
    }
}
