package com.voltcanary.device.configurable.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum NativeIndexStatus {
    PLANNED,
    READY;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static NativeIndexStatus fromWire(String value) {
        return valueOf(value);
    }
}
