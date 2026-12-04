package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Internal reservation reason code; canonical human-readable route explanations remain text. */
public enum ModelRouteReason {
    PINNED_EXPLICIT,
    AUTO_AUTHORIZED_ESCALATION,
    AUTO_LOWEST_RESERVED_COST,
    DEPLOYMENT_EMBEDDING;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static ModelRouteReason fromWire(String value) {
        return valueOf(value);
    }
}
