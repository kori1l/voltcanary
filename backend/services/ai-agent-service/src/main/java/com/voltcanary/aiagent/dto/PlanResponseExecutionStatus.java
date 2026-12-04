package com.voltcanary.aiagent.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;

/** Finite wire projection for a reviewed plan or an orchestration question in PlanResponse. */
public enum PlanResponseExecutionStatus {
    READY,
    NEEDS_INPUT,
    RUNNING,
    SUCCESS,
    PARTIAL_SUCCESS,
    FAILED,
    UNKNOWN,
    EXPIRED,
    SUPERSEDED,
    ACTIVE,
    WAITING_INPUT,
    WAITING_CONFIRMATION,
    WAITING_DATA,
    PAUSED,
    CANCELLED,
    SUCCEEDED;

    public static PlanResponseExecutionStatus from(ReviewedPlanStatus status) {
        return switch (status) {
            case READY -> READY;
            case NEEDS_INPUT -> NEEDS_INPUT;
            case RUNNING -> RUNNING;
            case SUCCESS -> SUCCESS;
            case PARTIAL_SUCCESS -> PARTIAL_SUCCESS;
            case FAILED -> FAILED;
            case UNKNOWN -> UNKNOWN;
            case EXPIRED -> EXPIRED;
            case SUPERSEDED -> SUPERSEDED;
        };
    }

    public static PlanResponseExecutionStatus from(PlanStatus status) {
        return switch (status) {
            case ACTIVE -> ACTIVE;
            case WAITING_INPUT -> WAITING_INPUT;
            case WAITING_CONFIRMATION -> WAITING_CONFIRMATION;
            case WAITING_DATA -> WAITING_DATA;
            case PAUSED -> PAUSED;
            case FAILED -> FAILED;
            case CANCELLED -> CANCELLED;
            case SUCCEEDED -> SUCCEEDED;
            case EXPIRED -> EXPIRED;
        };
    }

    /** Only a response backed by an immutable review may be used for execution. */
    public ReviewedPlanStatus reviewed() {
        return switch (this) {
            case READY -> ReviewedPlanStatus.READY;
            case NEEDS_INPUT -> ReviewedPlanStatus.NEEDS_INPUT;
            case RUNNING -> ReviewedPlanStatus.RUNNING;
            case SUCCESS -> ReviewedPlanStatus.SUCCESS;
            case PARTIAL_SUCCESS -> ReviewedPlanStatus.PARTIAL_SUCCESS;
            case FAILED -> ReviewedPlanStatus.FAILED;
            case UNKNOWN -> ReviewedPlanStatus.UNKNOWN;
            case EXPIRED -> ReviewedPlanStatus.EXPIRED;
            case SUPERSEDED -> ReviewedPlanStatus.SUPERSEDED;
            case
                ACTIVE,
                WAITING_INPUT,
                WAITING_CONFIRMATION,
                WAITING_DATA,
                PAUSED,
                CANCELLED,
                SUCCEEDED -> throw new IllegalStateException(
                "An orchestration question is not an executable review"
            );
        };
    }

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static PlanResponseExecutionStatus fromWire(String value) {
        return valueOf(value);
    }
}
