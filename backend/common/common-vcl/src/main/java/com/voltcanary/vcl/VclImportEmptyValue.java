package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Explicit import policy; unknown values never select a default. */
public enum VclImportEmptyValue {
    PRESERVE_EMPTY,
    AS_NULL,
    REJECT;

    @JsonCreator
    public static VclImportEmptyValue fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Import policy is required");
        }
        return valueOf(value);
    }

    public static VclImportEmptyValue parse(String value, String path) {
        try {
            return fromWire(value);
        } catch (IllegalArgumentException failure) {
            throw new VclException("IMPORT_CONVERSION_UNSUPPORTED", path);
        }
    }
}
