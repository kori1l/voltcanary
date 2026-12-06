package com.voltcanary.aiagent.domain;

/** Admission and lowering policies shared by strict schema generation and operation compilation. */
public final class DashboardOperationLimits {

    public static final int MIN_OPERATIONS = 1;
    public static final int MAX_OPERATIONS = 24;
    public static final int CURRENT_REVIEW_DISTANCE = 0;
    public static final int MIN_RESTORE_STEPS = 1;
    public static final int MAX_RESTORE_STEPS = 30;
    public static final int MAX_TITLE_CHARACTERS = 120;
    public static final int MAX_NOTE_CHARACTERS = 1000;
    public static final int MAX_SETTING_PATCHES = 32;
    public static final int MAX_FIELD_SET_ENTRIES = 50;
    public static final int MAX_CLARIFICATION_FIELDS = 12;
    public static final int MIN_HEIGHT_PERCENT = 1;
    public static final int MAX_HEIGHT_PERCENT = 400;
    public static final float PERCENT_SCALE = 100f;
    public static final int NOTE_HEIGHT_ROWS = 3;
    public static final int CURRENT_HEIGHT_ROWS = 1;
    public static final int MAP_HEIGHT_ROWS = 8;
    public static final int HISTORY_HEIGHT_ROWS = 5;
    public static final String ID_PATTERN = "[A-Za-z][A-Za-z0-9_-]{0,39}";
    public static final String FIELD_PATTERN = "[A-Za-z][A-Za-z0-9_.]{0,99}";
    public static final String ALL_TARGETS = "ALL";

    private DashboardOperationLimits() {}
}
