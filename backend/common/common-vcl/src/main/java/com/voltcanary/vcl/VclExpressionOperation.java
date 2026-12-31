package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;

/** Authored expression node shape; CALL has a separately typed scalar method. */
public enum VclExpressionOperation {
    CONST,
    FIELD,
    CALL;

    @JsonCreator
    public static VclExpressionOperation fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Expression operation is required");
        }
        return valueOf(value);
    }

    public boolean matches(JsonNode value) {
        return value != null && value.isTextual() && name().equals(value.textValue());
    }
}
