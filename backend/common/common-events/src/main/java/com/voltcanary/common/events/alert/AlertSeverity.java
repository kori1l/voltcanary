package com.voltcanary.common.events.alert;

import com.fasterxml.jackson.annotation.JsonCreator;
import java.util.Locale;

public enum AlertSeverity {
    INFO,
    WARNING,
    HIGH,
    CRITICAL;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static AlertSeverity fromWire(String value) {
        return valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
