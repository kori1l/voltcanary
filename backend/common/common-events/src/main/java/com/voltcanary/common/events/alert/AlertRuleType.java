package com.voltcanary.common.events.alert;

import com.fasterxml.jackson.annotation.JsonCreator;
import java.util.Locale;

public enum AlertRuleType {
    POWER_SPIKE,
    CONSUMPTION_GROWTH,
    LONG_CYCLE,
    OFFLINE,
    THRESHOLD,
    CUSTOM;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static AlertRuleType fromWire(String value) {
        return valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
