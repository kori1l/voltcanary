package com.voltcanary.aiagent.nativeops;

/** Field types admitted by native collection authoring. */
enum NativeCollectionFieldType {
    TEXT,
    BOOLEAN,
    INT64,
    DECIMAL,
    DATE,
    INSTANT,
    DURATION,
    ENUM,
    REF,
    INTERVAL,
    POINT;

    boolean numeric() {
        return this == INT64 || this == DECIMAL;
    }

    boolean businessKeyEligible() {
        return switch (this) {
            case TEXT, INT64, DATE, INSTANT, ENUM, REF -> true;
            default -> false;
        };
    }

    boolean indexEligible() {
        return this != INTERVAL && this != POINT;
    }
}
