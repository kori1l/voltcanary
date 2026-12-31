package com.voltcanary.dashboard.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import java.util.Arrays;
import java.util.Optional;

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

    /** Empty for a period that the composition and the templates do not offer. */
    public static Optional<CapabilityPeriod> named(String value) {
        return Arrays.stream(values())
            .filter(period -> period.name().equals(value))
            .findFirst();
    }

    public boolean sourceHistorySupported() {
        return switch (this) {
            case LAST_1_HOUR, LAST_6_HOURS, LAST_24_HOURS -> true;
            case LAST_7_DAYS, LAST_30_DAYS -> false;
        };
    }
}
