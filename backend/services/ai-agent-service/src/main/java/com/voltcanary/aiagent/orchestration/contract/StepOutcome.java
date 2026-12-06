package com.voltcanary.aiagent.orchestration.contract;

import java.util.Arrays;
import java.util.Optional;

/** Outcomes admitted by the step response wire contract. */
public enum StepOutcome {
    PREPARED,
    QUESTION,
    NEED_CONTEXT,
    NO_CHANGE,
    UNSUPPORTED,
    REPLAN_REQUIRED;

    public static Optional<StepOutcome> recognized(String value) {
        return Arrays.stream(values())
            .filter(outcome -> outcome.name().equals(value))
            .findFirst();
    }
}
