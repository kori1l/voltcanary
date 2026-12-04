package com.voltcanary.common.events.device;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum MaintenanceOutcomeSource {
    OPERATOR,
    TECHNICIAN,
    IMPORTED,
    SYSTEM;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static MaintenanceOutcomeSource fromWire(String value) {
        return valueOf(value);
    }
}
