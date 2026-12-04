package com.voltcanary.common.events.telemetry;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum MeasurementEligibility {
    LIVE,
    BACKFILL;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static MeasurementEligibility fromWire(String value) {
        return valueOf(value);
    }
}
