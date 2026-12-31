package com.voltcanary.vcl;

public enum VclSourceMappingGap {
    EXACT_NUMERIC_CONVERSION_REQUIRED,
    UNIT_MAPPING_REQUIRED;

    public static VclSourceMappingGap fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Source mapping gap is required");
        }
        return valueOf(value);
    }
}
