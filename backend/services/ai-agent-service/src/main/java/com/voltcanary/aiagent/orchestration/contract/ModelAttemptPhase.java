package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Budget-ledger phase, including deployment embeddings outside routing-policy admission. */
public enum ModelAttemptPhase {
    PLANNER,
    STEP,
    REPAIR,
    VERIFY,
    CONSULT,
    EMBEDDING;

    public static ModelAttemptPhase fromModelCall(ModelCallPhase phase) {
        return switch (phase) {
            case PLANNER -> PLANNER;
            case STEP -> STEP;
            case REPAIR -> REPAIR;
            case VERIFY -> VERIFY;
            case CONSULT -> CONSULT;
        };
    }

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static ModelAttemptPhase fromWire(String value) {
        return valueOf(value);
    }
}
