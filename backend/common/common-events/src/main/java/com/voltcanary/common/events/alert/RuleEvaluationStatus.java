package com.voltcanary.common.events.alert;

import com.fasterxml.jackson.annotation.JsonCreator;
import java.util.Locale;

public enum RuleEvaluationStatus {
    EVALUATED,
    NO_DATA,
    NOT_SUPPORTED,
    INSUFFICIENT_DATA,
    VALID_NOT_EVALUATED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static RuleEvaluationStatus fromWire(String value) {
        return valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
