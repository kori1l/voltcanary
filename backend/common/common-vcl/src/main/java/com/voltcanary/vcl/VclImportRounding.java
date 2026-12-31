package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;
import java.math.RoundingMode;

/** Import precision policy maps explicitly to the JDK rounding contract. */
public enum VclImportRounding {
    REJECT(RoundingMode.UNNECESSARY),
    HALF_EVEN(RoundingMode.HALF_EVEN);

    private final RoundingMode mode;

    VclImportRounding(RoundingMode mode) {
        this.mode = mode;
    }

    public RoundingMode roundingMode() {
        return mode;
    }

    @JsonCreator
    public static VclImportRounding fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Import rounding is required");
        }
        return valueOf(value);
    }

    public static VclImportRounding parse(String value, String path) {
        try {
            return fromWire(value);
        } catch (IllegalArgumentException failure) {
            throw new VclException("IMPORT_CONVERSION_UNSUPPORTED", path);
        }
    }
}
