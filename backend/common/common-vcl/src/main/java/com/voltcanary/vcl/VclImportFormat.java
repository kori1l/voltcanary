package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Shared current import vocabulary; execution budgets belong to the owner policy. */
public enum VclImportFormat {
    CSV,
    JSONL;

    @JsonCreator
    public static VclImportFormat fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Import selection is required");
        }
        return valueOf(value);
    }

    public static VclImportFormat parse(String value) {
        try {
            return fromWire(value);
        } catch (IllegalArgumentException failure) {
            throw new VclException("FORMAT_INVALID", "");
        }
    }
}
