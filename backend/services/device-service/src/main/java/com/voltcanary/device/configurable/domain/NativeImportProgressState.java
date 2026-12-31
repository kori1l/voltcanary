package com.voltcanary.device.configurable.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.voltcanary.vcl.VclException;

/** Stored import state subset; API status is an explicit projection. */
public enum NativeImportProgressState {
    RUNNING,
    PARTIAL,
    SUCCEEDED,
    CANCELLED,
    FAILED;

    @JsonCreator
    public static NativeImportProgressState fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Import state is required");
        }
        return valueOf(value);
    }

    public static NativeImportProgressState fromStored(String value) {
        try {
            return fromWire(value);
        } catch (IllegalArgumentException invalid) {
            throw new VclException("IMPORT_INTEGRITY", "");
        }
    }

    public NativeImportStatus toStatus() {
        return switch (this) {
            case RUNNING -> NativeImportStatus.RUNNING;
            case PARTIAL -> NativeImportStatus.PARTIAL;
            case SUCCEEDED -> NativeImportStatus.SUCCEEDED;
            case CANCELLED -> NativeImportStatus.CANCELLED;
            case FAILED -> NativeImportStatus.FAILED;
        };
    }
}
