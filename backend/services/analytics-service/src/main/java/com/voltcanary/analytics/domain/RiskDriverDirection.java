package com.voltcanary.analytics.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;

/** Signed model contribution or global feature importance; never inferred from display text. */
public enum RiskDriverDirection {
    INCREASES_RISK("increases_risk"),
    DECREASES_RISK("decreases_risk"),
    MODEL_IMPORTANCE("model_importance");

    private final String wireValue;

    RiskDriverDirection(String wireValue) {
        this.wireValue = wireValue;
    }

    @JsonValue
    public String wireValue() {
        return wireValue;
    }

    @JsonCreator
    public static RiskDriverDirection fromWire(String value) {
        return Arrays.stream(values())
            .filter(direction -> direction.wireValue.equals(value))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("Unsupported risk driver direction"));
    }
}
