package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;

/** Closed vocabulary for QueryConsistency; wire names remain explicit. */
public enum VclQueryConsistency {
    LIVE,
    SNAPSHOT,
    HISTORY;

    @JsonCreator
    public static VclQueryConsistency fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("QueryConsistency is required");
        }
        return valueOf(value);
    }

    /** Admission of a textual value at an untyped JSON boundary. */
    public boolean matches(JsonNode value) {
        return value != null && value.isTextual() && name().equals(value.textValue());
    }
}
