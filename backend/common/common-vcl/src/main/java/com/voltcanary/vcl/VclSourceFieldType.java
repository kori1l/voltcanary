package com.voltcanary.vcl;

import com.voltcanary.common.events.telemetry.TelemetryFieldType;

/** The six field types admitted by the source-binding profile, independent of capture readiness. */
public enum VclSourceFieldType {
    BOOLEAN(TelemetryFieldType.BOOLEAN),
    TEXT(TelemetryFieldType.STRING),
    DECIMAL(TelemetryFieldType.DECIMAL),
    POINT(TelemetryFieldType.POINT),
    REF(TelemetryFieldType.SPATIAL_REF),
    INSTANT(TelemetryFieldType.INSTANT);

    private final TelemetryFieldType sourceType;

    VclSourceFieldType(TelemetryFieldType sourceType) {
        this.sourceType = sourceType;
    }

    public TelemetryFieldType sourceType() {
        return sourceType;
    }

    public static VclSourceFieldType fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Source field type is required");
        }
        return valueOf(value);
    }

    /** Projected metadata only: legacy NUMBER still requires a separately pinned exact conversion. */
    public static VclSourceFieldType project(TelemetryFieldType type) {
        return switch (type) {
            case BOOLEAN -> BOOLEAN;
            case STRING -> TEXT;
            case NUMBER, DECIMAL -> DECIMAL;
            case POINT -> POINT;
            case SPATIAL_REF -> REF;
            case INSTANT -> INSTANT;
        };
    }
}
