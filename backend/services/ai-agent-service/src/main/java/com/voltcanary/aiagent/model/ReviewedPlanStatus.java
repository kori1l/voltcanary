package com.voltcanary.aiagent.model;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Execution eligibility and durable outcome of an immutable reviewed plan. */
public enum ReviewedPlanStatus {
    READY,
    NEEDS_INPUT,
    RUNNING,
    UNKNOWN,
    EXPIRED,
    SUPERSEDED,
    SUCCESS,
    PARTIAL_SUCCESS,
    FAILED;

    public boolean awaitingExecution() {
        return this == READY || this == NEEDS_INPUT;
    }

    public boolean executionStarted() {
        return switch (this) {
            case RUNNING, UNKNOWN, SUCCESS, PARTIAL_SUCCESS -> true;
            case READY, NEEDS_INPUT, EXPIRED, SUPERSEDED, FAILED -> false;
        };
    }

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static ReviewedPlanStatus fromWire(String value) {
        return valueOf(value);
    }
}
