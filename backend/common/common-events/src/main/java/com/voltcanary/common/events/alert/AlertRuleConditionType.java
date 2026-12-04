package com.voltcanary.common.events.alert;

import com.fasterxml.jackson.annotation.JsonCreator;
import java.util.Locale;

public enum AlertRuleConditionType {
    ABOVE_THRESHOLD,
    BELOW_THRESHOLD,
    BASELINE_MULTIPLIER,
    GROWTH_RATE,
    MISSING_TELEMETRY,
    LONG_HIGH_RUN;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static AlertRuleConditionType fromWire(String value) {
        return valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
