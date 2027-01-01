package com.voltcanary.vcl;

import com.fasterxml.jackson.databind.JsonNode;

/** Reducers admitted by a VCL window aggregate. */
public enum VclReducer {
    COUNT,
    SUM,
    MIN,
    MAX,
    AVG;

    public static VclReducer parse(JsonNode value, String path) {
        if (value == null || !value.isTextual()) {
            throw new VclException("REDUCER_INVALID", path);
        }
        try {
            return valueOf(value.textValue());
        } catch (IllegalArgumentException failure) {
            throw new VclException("REDUCER_INVALID", path);
        }
    }

    public boolean matches(JsonNode value) {
        return value != null && value.isTextual() && name().equals(value.textValue());
    }
}
