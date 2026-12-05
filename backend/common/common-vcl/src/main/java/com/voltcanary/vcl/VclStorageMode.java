package com.voltcanary.vcl;

import com.fasterxml.jackson.databind.JsonNode;

public enum VclStorageMode {
    NATIVE,
    EXTERNAL,
    PROJECTED;

    /** A projection check also accepts absent unrelated JSON paths without assigning a default. */
    public boolean matches(JsonNode value) {
        return value.isTextual() && name().equals(value.textValue());
    }

    public static VclStorageMode parse(JsonNode value, String path) {
        try {
            return valueOf(value.asText());
        } catch (IllegalArgumentException invalid) {
            throw new VclException("TARGET_MODE_MISMATCH", path);
        }
    }
}
