package com.voltcanary.dashboard.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.voltcanary.common.events.telemetry.TelemetryFieldType;
import java.util.Arrays;

public enum VehicleFieldValueType {
    NUMBER("number"),
    BOOLEAN("boolean"),
    STRING("string");

    private final String wireValue;

    VehicleFieldValueType(String wireValue) {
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
    public static VehicleFieldValueType fromWire(String value) {
        return Arrays.stream(values())
            .filter(type -> type.wireValue.equals(value))
            .findFirst()
            .orElseThrow(() ->
                new IllegalArgumentException("Unsupported VehicleFieldValueType: " + value)
            );
    }

    public static VehicleFieldValueType fromTelemetry(TelemetryFieldType type) {
        return switch (type) {
            case NUMBER -> NUMBER;
            case BOOLEAN -> BOOLEAN;
            case STRING -> STRING;
            case DECIMAL, POINT, SPATIAL_REF, INSTANT -> throw new IllegalArgumentException(
                "Unsupported vehicle field type: " + type.wireValue()
            );
        };
    }
}
