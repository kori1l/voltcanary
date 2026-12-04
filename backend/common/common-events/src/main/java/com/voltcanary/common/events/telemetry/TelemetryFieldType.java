package com.voltcanary.common.events.telemetry;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;

public enum TelemetryFieldType {
    NUMBER("number"),
    BOOLEAN("boolean"),
    STRING("string"),
    DECIMAL("decimal"),
    POINT("point"),
    SPATIAL_REF("spatial_ref"),
    INSTANT("instant");

    private final String wireValue;

    TelemetryFieldType(String wireValue) {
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
    public static TelemetryFieldType fromWire(String value) {
        return Arrays.stream(values())
            .filter(type -> type.wireValue.equals(value))
            .findFirst()
            .orElseThrow(() ->
                new IllegalArgumentException("Unsupported TelemetryFieldType: " + value)
            );
    }
}
