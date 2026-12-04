package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Availability projected by the assistant's budget contract. */
public enum BudgetStatus {
    AVAILABLE,
    RESERVED,
    EXHAUSTED,
    UNCERTAIN;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static BudgetStatus fromWire(String value) {
        return valueOf(value);
    }
}
