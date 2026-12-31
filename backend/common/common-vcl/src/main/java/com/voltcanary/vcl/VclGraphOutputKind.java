package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Graph port outputs, independent of scalar value types. */
public enum VclGraphOutputKind {
    EVENT,
    SESSION,
    WITNESS,
    DECISION,
    MEASURE,
    ALERT;

    @JsonCreator
    public static VclGraphOutputKind fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Graph output kind is required");
        }
        return valueOf(value);
    }
}
