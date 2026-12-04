package com.voltcanary.common.events;

/** Integer bounds shared by JSON producers and JavaScript consumers. */
public final class JsonIntegerRange {

    public static final long MAX_SAFE_INTEGER = 9_007_199_254_740_991L;
    public static final long MIN_SAFE_INTEGER = -MAX_SAFE_INTEGER;

    private JsonIntegerRange() {}
}
