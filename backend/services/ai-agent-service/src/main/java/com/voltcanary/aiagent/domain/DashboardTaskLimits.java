package com.voltcanary.aiagent.domain;

/** Bounds of a durable dashboard task and its accepted turns. */
public final class DashboardTaskLimits {

    public static final int SCHEMA_VERSION = 1;
    public static final long INITIAL_REVISION = 0L;
    public static final int MAX_NAME_CHARACTERS = 80;
    public static final int MAX_SELECTED_DEVICES = 100;
    public static final int MAX_DEVICE_SOURCES = 20;
    public static final int MAX_SOURCE_ID_CHARACTERS = 255;
    public static final int SINGLE_SELECTED_DEVICE = 1;
    public static final int MAX_CLARIFICATION_CHARACTERS = 2000;
    public static final int MAX_PENDING_REQUEST_CHARACTERS = 6000;
    public static final int MAX_REQUEST_CHARACTERS = 8000;
    public static final int MAX_CONTINUATIONS = 30;
    public static final int MAX_PENDING_CHANGES = 1 + MAX_CONTINUATIONS;

    private DashboardTaskLimits() {}
}
