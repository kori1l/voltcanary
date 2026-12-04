package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Phases admitted by the model-routing policy and qualification protocol. */
public enum ModelCallPhase {
    PLANNER,
    STEP,
    REPAIR,
    VERIFY,
    CONSULT;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static ModelCallPhase fromWire(String value) {
        return valueOf(value);
    }
}
