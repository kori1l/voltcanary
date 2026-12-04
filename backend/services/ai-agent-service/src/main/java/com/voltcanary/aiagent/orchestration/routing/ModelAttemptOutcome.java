package com.voltcanary.aiagent.orchestration.routing;

import com.voltcanary.aiagent.orchestration.contract.ModelAttemptStatus;

/** Only terminal outcomes may finish a reserved model call. */
public enum ModelAttemptOutcome {
    SUCCEEDED(ModelAttemptStatus.SUCCEEDED),
    FAILED(ModelAttemptStatus.FAILED),
    UNCERTAIN(ModelAttemptStatus.UNCERTAIN);

    private final ModelAttemptStatus status;

    ModelAttemptOutcome(ModelAttemptStatus status) {
        this.status = status;
    }

    public ModelAttemptStatus status() {
        return status;
    }
}
