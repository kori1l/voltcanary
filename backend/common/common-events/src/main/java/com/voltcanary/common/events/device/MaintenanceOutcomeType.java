package com.voltcanary.common.events.device;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum MaintenanceOutcomeType {
    CONFIRMED_FAILURE,
    CORRECTIVE_MAINTENANCE,
    PREVENTIVE_MAINTENANCE,
    INSPECTION_NORMAL,
    FALSE_POSITIVE,
    SENSOR_FAULT,
    UNRESOLVED_ANOMALY,
    UNKNOWN;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static MaintenanceOutcomeType fromWire(String value) {
        return valueOf(value);
    }
}
