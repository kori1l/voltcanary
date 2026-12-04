package com.voltcanary.device.domain;

/** Admission and change-feed policy for reported maintenance outcomes. */
public final class MaintenanceOutcomePolicy {

    public static final int MAX_FAILURE_MODE_CHARACTERS = 255;
    public static final int MAX_COMPONENT_CHARACTERS = 255;
    public static final int MAX_NOTES_CHARACTERS = 5000;
    public static final int MIN_DOWNTIME_MINUTES = 0;
    public static final double MIN_CONFIDENCE = 0.0;
    public static final double MAX_CONFIDENCE = 1.0;
    public static final double DEFAULT_CONFIDENCE = MAX_CONFIDENCE;
    public static final int MIN_CHANGE_ROWS = 1;
    public static final int DEFAULT_CHANGE_ROWS = 100;
    public static final int MAX_CHANGE_ROWS = 500;
    public static final long INITIAL_REVISION = 1L;

    private MaintenanceOutcomePolicy() {}
}
