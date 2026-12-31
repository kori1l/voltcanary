package com.voltcanary.device.configurable.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.voltcanary.vcl.VclException;

/** Stored import state subset; API status is an explicit projection. */
public enum NativeImportReviewState {
    PREPARED,
    REJECTED,
    SUCCEEDED,
    CANCELLED;

    @JsonCreator
    public static NativeImportReviewState fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Import state is required");
        }
        return valueOf(value);
    }

    public static NativeImportReviewState fromStored(String value) {
        try {
            return fromWire(value);
        } catch (IllegalArgumentException invalid) {
            throw new VclException("IMPORT_INTEGRITY", "");
        }
    }

    public NativeImportStatus toStatus() {
        return switch (this) {
            case PREPARED -> NativeImportStatus.PREPARED;
            case REJECTED -> NativeImportStatus.REJECTED;
            case SUCCEEDED -> NativeImportStatus.SUCCEEDED;
            case CANCELLED -> NativeImportStatus.CANCELLED;
        };
    }
}
