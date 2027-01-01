package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;

/** Closed vocabulary for QueryPageReason; wire names remain explicit. */
public enum VclQueryPageReason {
    PAGE_LIMIT,
    LIVE_DATA_CHANGED;

    @JsonCreator
    public static VclQueryPageReason fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("QueryPageReason is required");
        }
        return valueOf(value);
    }

    /** Admission of a textual value at an untyped JSON boundary. */
    public boolean matches(JsonNode value) {
        return value != null && value.isTextual() && name().equals(value.textValue());
    }
}
