package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;

/** Closed vocabulary for LookupTemporalMode; wire names remain explicit. */
public enum VclLookupTemporalMode {
    EVENT_TIME,
    INTERVAL_SPLIT;

    @JsonCreator
    public static VclLookupTemporalMode fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("LookupTemporalMode is required");
        }
        return valueOf(value);
    }

    /** Admission of a textual value at an untyped JSON boundary. */
    public boolean matches(JsonNode value) {
        return value != null && value.isTextual() && name().equals(value.textValue());
    }
}
