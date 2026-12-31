package com.voltcanary.common.business.source;

import java.util.Locale;

/** Lifecycle of an owner-managed data source. */
public enum SourceStatus {
    ACTIVE,
    DISABLED,
    REVOKED;

    public static SourceStatus parse(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Source status is required");
        }
        return valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
