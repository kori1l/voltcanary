package com.voltcanary.dashboard.contract;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;

/** Columns admitted by a location-matrix query. */
public enum MatrixColumn {
    REGISTERED("registered"),
    FRESHNESS("freshness"),
    RISK("risk"),
    ACTIVE_INCIDENTS("activeIncidents"),
    CRITICAL_INCIDENTS("criticalIncidents"),
    ENERGY("energy");

    private final String wireValue;

    MatrixColumn(String wireValue) {
        this.wireValue = wireValue;
    }

    @JsonValue
    public String wireValue() {
        return wireValue;
    }

    @JsonCreator
    public static MatrixColumn fromWire(String value) {
        return Arrays.stream(values())
            .filter(column -> column.wireValue.equals(value))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("Unsupported matrix column: " + value));
    }
}
