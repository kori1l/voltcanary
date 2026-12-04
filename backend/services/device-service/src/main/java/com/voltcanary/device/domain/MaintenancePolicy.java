package com.voltcanary.device.domain;

/** Maintenance admission, list and revision policy. */
public final class MaintenancePolicy {

    public static final int MAX_TITLE_CHARACTERS = 255;
    public static final int MAX_DESCRIPTION_CHARACTERS = 5000;
    public static final int MAX_CANCELLATION_REASON_CHARACTERS = 1000;
    public static final int DEFAULT_LIST_ROWS = 100;
    public static final int MAX_LIST_ROWS = 200;
    public static final int MIN_LIST_ROWS = 1;
    public static final int FIRST_OFFSET = 0;
    public static final long INITIAL_REVISION = 1L;

    private MaintenancePolicy() {}
}
