package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;

/** Closed vocabulary for AsOfStatus; wire names remain explicit. */
public enum VclAsOfStatus {
    KNOWN,
    UNKNOWN;

    @JsonCreator
    public static VclAsOfStatus fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("AsOfStatus is required");
        }
        return valueOf(value);
    }

    /** Admission of a textual value at an untyped JSON boundary. */
    public boolean matches(JsonNode value) {
        return value != null && value.isTextual() && name().equals(value.textValue());
    }
}
