package com.voltcanary.simulator.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;

public enum SimulationProtocol {
    HTTP,
    MQTT;

    @JsonCreator
    public static SimulationProtocol fromWire(JsonNode value) {
        if (value == null || !value.isTextual()) {
            throw new IllegalArgumentException("Simulation protocol must be a textual name");
        }
        return valueOf(value.textValue());
    }
}
