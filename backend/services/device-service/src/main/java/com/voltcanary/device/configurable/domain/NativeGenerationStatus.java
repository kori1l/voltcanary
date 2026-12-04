package com.voltcanary.device.configurable.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Physical native generation journal states, separate from review and dataset state. */
public enum NativeGenerationStatus {
    PROVISIONING,
    READY,
    ACTIVE,
    RETIRED,
    ARCHIVED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static NativeGenerationStatus fromWire(String value) {
        return valueOf(value);
    }
}
