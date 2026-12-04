package com.voltcanary.dashboard.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum CapabilityPeriod {
    LAST_1_HOUR,
    LAST_6_HOURS,
    LAST_24_HOURS,
    LAST_7_DAYS,
    LAST_30_DAYS;

    @JsonCreator
    public static CapabilityPeriod fromWire(String value) {
        return valueOf(value);
    }

    public boolean sourceHistorySupported() {
        return switch (this) {
            case LAST_1_HOUR, LAST_6_HOURS, LAST_24_HOURS -> true;
            case LAST_7_DAYS, LAST_30_DAYS -> false;
        };
    }
}
