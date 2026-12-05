package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.databind.JsonNode;

/** Conversions admitted by source mapping, independent of import conversion capabilities. */
public enum VclSourceMappingMethod {
    IDENTITY("identity"),
    PARSE_BOOLEAN(VclBooleanTokens.METHOD);

    private final String wireValue;

    VclSourceMappingMethod(String wireValue) {
        this.wireValue = wireValue;
    }

    @JsonValue
    public String wireValue() {
        return wireValue;
    }

    public boolean matches(JsonNode value) {
        return value != null && value.isTextual() && wireValue.equals(value.textValue());
    }
}
