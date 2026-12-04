package com.voltcanary.common.events.device;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum MaintenanceWindowEventType {
    MAINTENANCE_WINDOW_CREATED,
    MAINTENANCE_WINDOW_UPDATED,
    MAINTENANCE_WINDOW_CANCELLED,
    MAINTENANCE_WINDOW_FINISHED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static MaintenanceWindowEventType fromWire(String value) {
        return valueOf(value);
    }
}
