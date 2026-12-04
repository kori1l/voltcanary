package com.voltcanary.common.events.device;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum DeviceStatus {
    ACTIVE,
    DISABLED,
    OFFLINE,
    DECOMMISSIONED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static DeviceStatus fromWire(String value) {
        return valueOf(value);
    }
}
