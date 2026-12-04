package com.voltcanary.dashboard.contract;

import java.util.Arrays;
import java.util.Optional;

/** Recognized source-bound position widgets within the extensible widget registry. */
public enum PositionWidgetKind {
    MAP("vehicle-map"),
    VALUE("vehicle-value"),
    TIMELINE("vehicle-timeline");

    private final String wireValue;

    PositionWidgetKind(String wireValue) {
        this.wireValue = wireValue;
    }

    public String wireValue() {
        return wireValue;
    }

    public static Optional<PositionWidgetKind> fromType(String value) {
        return Arrays.stream(values())
            .filter(kind -> kind.wireValue.equals(value))
            .findFirst();
    }
}
