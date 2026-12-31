package com.voltcanary.telemetry.domain;

/** How much of the expected time has usable evidence. */
public enum EnergyCoverage {
    UNKNOWN,
    PARTIAL,
    COMPLETE;

    /** Absorbs rounding of summed intervals. */
    private static final double TOLERANCE = 0.000001;

    /** Both values use the same unit: seconds, or a fraction of one. */
    public static EnergyCoverage of(double covered, double expected) {
        if (covered == 0) {
            return UNKNOWN;
        }
        return covered >= expected - TOLERANCE ? COMPLETE : PARTIAL;
    }
}
