package com.voltcanary.common.events.device;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum MaintenanceOutcomeSeverity {
    LOW,
    MEDIUM,
    HIGH,
    CRITICAL;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static MaintenanceOutcomeSeverity fromWire(String value) {
        return valueOf(value);
    }
}
