package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;

/** Closed vocabulary for AsOfReason; wire names remain explicit. */
public enum VclAsOfReason {
    ASOF_MISSING,
    ASOF_AMBIGUOUS,
    ASOF_INTERVAL_UNKNOWN;

    @JsonCreator
    public static VclAsOfReason fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("AsOfReason is required");
        }
        return valueOf(value);
    }

    /** Admission of a textual value at an untyped JSON boundary. */
    public boolean matches(JsonNode value) {
        return value != null && value.isTextual() && name().equals(value.textValue());
    }
}
