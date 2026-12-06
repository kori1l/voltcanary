package com.voltcanary.vcl;

import com.fasterxml.jackson.databind.JsonNode;

/** Assignment modes admitted by an aggregate window. */
public enum VclWindowKind {
    CALENDAR,
    FIXED,
    ROLLING;

    public static VclWindowKind parse(JsonNode value, String path) {
        if (value == null || !value.isTextual()) throw new VclException(
            "WINDOW_CONFIG_INVALID",
            path
        );
        try {
            return valueOf(value.textValue());
        } catch (IllegalArgumentException failure) {
            throw new VclException("WINDOW_CONFIG_INVALID", path);
        }
    }
}
