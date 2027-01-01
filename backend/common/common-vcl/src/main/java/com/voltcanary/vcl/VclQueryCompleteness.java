package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;

/** Closed vocabulary for QueryCompleteness; wire names remain explicit. */
public enum VclQueryCompleteness {
    PARTIAL,
    UNKNOWN,
    COMPLETE;

    @JsonCreator
    public static VclQueryCompleteness fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("QueryCompleteness is required");
        }
        return valueOf(value);
    }

    /** Admission of a textual value at an untyped JSON boundary. */
    public boolean matches(JsonNode value) {
        return value != null && value.isTextual() && name().equals(value.textValue());
    }
}
