package com.voltcanary.dashboard.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.voltcanary.common.business.position.PositionFreshness;

public enum CapabilitySourceFreshness {
    FRESH,
    STALE,
    NO_DATA,
    UNKNOWN;

    @JsonCreator
    public static CapabilitySourceFreshness fromWire(String value) {
        if (UNKNOWN.name().equals(value)) {
            return UNKNOWN;
        }
        return fromPosition(PositionFreshness.valueOf(value));
    }

    public static CapabilitySourceFreshness fromPosition(PositionFreshness value) {
        return switch (value) {
            case FRESH -> FRESH;
            case STALE -> STALE;
            case NO_DATA -> NO_DATA;
        };
    }
}
