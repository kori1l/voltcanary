package com.voltcanary.vcl;

/** Shared exact-one snapshot lookup wire budgets. Owner SQL budgets are independent. */
public final class VclAsOfProfile {

    public static final int MAX_KEY_FIELDS = 8;
    public static final int MAX_SPLIT_SEGMENTS = 513;
    public static final int MANIFEST_FIELD_COUNT = 9;
    public static final int NANOS_PER_MICROSECOND = 1000;

    private VclAsOfProfile() {}
}
