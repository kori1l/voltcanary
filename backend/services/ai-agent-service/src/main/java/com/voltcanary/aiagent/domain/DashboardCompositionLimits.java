package com.voltcanary.aiagent.domain;

/** Bounds of the assistant composition seam, independent of durable task selection limits. */
public final class DashboardCompositionLimits {

    public static final int MAX_WIDGETS = 12;
    public static final int MAX_DEVICES = 20;
    public static final int MAX_SOURCES = 20;
    public static final int MAX_METRICS = 100;
    public static final int MAX_NAME_CHARACTERS = 80;
    public static final int MIN_HEIGHT_ROWS = 1;
    public static final int MAX_HEIGHT_ROWS = 12;
    public static final int DEFAULT_HEIGHT_ROWS = 4;

    private DashboardCompositionLimits() {}
}
