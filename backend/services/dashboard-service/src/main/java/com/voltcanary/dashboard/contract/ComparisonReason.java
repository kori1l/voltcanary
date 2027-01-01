package com.voltcanary.dashboard.contract;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;

/** Why a comparison has no difference or no percentage. */
public enum ComparisonReason {
    UNAVAILABLE_EVIDENCE,
    NUMERIC_OVERFLOW,
    ZERO_BASELINE,
    INCOMPATIBLE_UNITS,
    NON_RATIO_UNIT;

    @JsonValue
    public String wireValue() {
        return name().toLowerCase(Locale.ROOT);
    }
}
