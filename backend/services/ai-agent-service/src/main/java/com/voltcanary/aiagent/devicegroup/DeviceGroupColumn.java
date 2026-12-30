package com.voltcanary.aiagent.devicegroup;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;

/** Meaning of one column in a pasted device list. */
public enum DeviceGroupColumn {
    EXTERNAL_ID("externalId"),
    NAME("name"),
    TYPE("type"),
    PROTOCOL("protocol"),
    ENDPOINT("endpoint"),
    MANUFACTURER("manufacturer"),
    MODEL("model"),
    IGNORED("ignored");

    private final String wireValue;

    DeviceGroupColumn(String wireValue) {
        this.wireValue = wireValue;
    }

    @JsonValue
    public String wireValue() {
        return wireValue;
    }

    static DeviceGroupColumn fromWire(String value) {
        return Arrays.stream(values())
            .filter(column -> column.wireValue.equals(value))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("Unknown device list column"));
    }
}
