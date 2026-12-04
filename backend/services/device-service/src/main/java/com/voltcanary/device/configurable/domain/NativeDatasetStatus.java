package com.voltcanary.device.configurable.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum NativeDatasetStatus {
    PROVISIONING,
    READY,
    FAILED,
    ARCHIVED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static NativeDatasetStatus fromWire(String value) {
        return valueOf(value);
    }
}
