package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Server-assigned provenance for a parameter value. */
public enum ParameterOrigin {
    USER_EXPLICIT,
    MODEL_PROPOSED,
    USER_CONFIRMED,
    DOMAIN_RECEIPT;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static ParameterOrigin fromWire(String value) {
        return valueOf(value);
    }

    public boolean confirmsWithoutReceipt() {
        return this == USER_EXPLICIT || this == USER_CONFIRMED;
    }
}
