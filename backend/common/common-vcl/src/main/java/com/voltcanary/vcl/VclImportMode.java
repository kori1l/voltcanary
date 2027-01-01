package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Shared current import vocabulary; execution budgets belong to the owner policy. */
public enum VclImportMode {
    ATOMIC_INSERT,
    ATOMIC_UPSERT,
    STAGED_REPLACE,
    CHUNKED_UPSERT;

    @JsonCreator
    public static VclImportMode fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Import selection is required");
        }
        return valueOf(value);
    }

    public static VclImportMode parse(String value) {
        try {
            return fromWire(value);
        } catch (IllegalArgumentException failure) {
            throw new VclException("UNSUPPORTED_IMPORT_MODE", "");
        }
    }

    public boolean isAtomic() {
        return switch (this) {
            case ATOMIC_INSERT, ATOMIC_UPSERT -> true;
            case STAGED_REPLACE, CHUNKED_UPSERT -> false;
        };
    }
}
