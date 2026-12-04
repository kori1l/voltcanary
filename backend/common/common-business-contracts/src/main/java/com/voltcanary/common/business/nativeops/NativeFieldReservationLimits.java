package com.voltcanary.common.business.nativeops;

/** Field identity bounds shared by reservation admission and owner response validation. */
public final class NativeFieldReservationLimits {

    public static final int MIN_FIELDS = 1;
    public static final int MAX_FIELDS = 64;

    private NativeFieldReservationLimits() {}
}
