package com.voltcanary.common.events.alert;

import com.fasterxml.jackson.annotation.JsonCreator;
import java.util.Locale;

public enum AlertRuleScopeType {
    FLEET,
    LOCATION,
    DEVICE_TYPE,
    DEVICE;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static AlertRuleScopeType fromWire(String value) {
        return valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
