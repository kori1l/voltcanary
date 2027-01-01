package com.voltcanary.simulator.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;

public enum SimulationProfile {
    GENERIC_APPLIANCE,
    FRIDGE,
    AIR_CONDITIONER,
    BOILER,
    PUMP,
    HEATER,
    VEHICLE_GPS;

    @JsonCreator
    public static SimulationProfile fromWire(JsonNode value) {
        if (value == null || !value.isTextual()) {
            throw new IllegalArgumentException("Simulation profile must be a textual name");
        }
        return valueOf(value.textValue());
    }
}
