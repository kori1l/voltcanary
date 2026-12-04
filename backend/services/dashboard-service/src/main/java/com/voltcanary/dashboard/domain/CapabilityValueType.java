package com.voltcanary.dashboard.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;

public enum CapabilityValueType {
    NUMBER("number"),
    BOOLEAN("boolean"),
    STRING("string"),
    COORDINATES("coordinates"),
    DOMAIN_FACTS("domain-facts");

    private final String wireValue;

    CapabilityValueType(String wireValue) {
        this.wireValue = wireValue;
    }

    @Override
    public String toString() {
        return wireValue;
    }

    @JsonValue
    public String wireValue() {
        return wireValue;
    }

    @JsonCreator
    public static CapabilityValueType fromWire(String value) {
        return Arrays.stream(values())
            .filter(type -> type.wireValue.equals(value))
            .findFirst()
            .orElseThrow(() ->
                new IllegalArgumentException("Unsupported CapabilityValueType: " + value)
            );
    }

    public static CapabilityValueType fromVehicle(VehicleFieldValueType type) {
        return switch (type) {
            case NUMBER -> NUMBER;
            case BOOLEAN -> BOOLEAN;
            case STRING -> STRING;
        };
    }
}
