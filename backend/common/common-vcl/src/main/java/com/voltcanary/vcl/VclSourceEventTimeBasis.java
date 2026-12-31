package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum VclSourceEventTimeBasis {
    SOURCE_EVENT_TIME_V1;

    @JsonCreator
    public static VclSourceEventTimeBasis fromWire(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Source event-time basis is required");
        }
        return valueOf(value);
    }
}
