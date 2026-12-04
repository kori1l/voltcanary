package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** How an admitted routing policy chooses a configured model. */
public enum ModelRoutingMode {
    PINNED,
    AUTO;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static ModelRoutingMode fromWire(String value) {
        return valueOf(value);
    }
}
