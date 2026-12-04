package com.voltcanary.common.events.telemetry;

import java.util.regex.Pattern;

/** Bounds shared by source policies and their selected telemetry values. */
public final class TelemetryFieldConstraints {

    public static final int MAX_FIELDS = 32;
    public static final int MAX_KEY_LENGTH = 64;
    public static final int MAX_PATH_SEGMENTS = 4;
    public static final int MAX_LABEL_LENGTH = 80;
    public static final int MAX_UNIT_LENGTH = 24;
    public static final int MAX_TEXT_LENGTH = 512;
    public static final double MAX_NUMBER_MAGNITUDE = 1e12;
    public static final int MAX_DECIMAL_TEXT_LENGTH = 52;
    public static final int MAX_DECIMAL_PRECISION = 38;
    public static final int MAX_DECIMAL_SCALE = 12;
    public static final int MAX_LONGITUDE_DEGREES = 180;
    public static final int MAX_LATITUDE_DEGREES = 90;
    public static final int MAX_INSTANT_TEXT_LENGTH = 27;
    public static final int MIN_INSTANT_YEAR = 1;
    public static final int MAX_INSTANT_YEAR = 9999;
    public static final int NANOSECONDS_PER_MICROSECOND = 1000;
    public static final String DIMENSIONLESS_UNIT = "1";
    public static final String BOOLEAN_UNIT = "boolean";
    public static final Pattern FIELD_KEY = Pattern.compile(
        "[A-Za-z][A-Za-z0-9_.]{0," + (MAX_KEY_LENGTH - 1) + "}"
    );
    public static final Pattern FIELD_PATH = Pattern.compile(
        "[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*){0," + (MAX_PATH_SEGMENTS - 1) + "}"
    );
    public static final Pattern EXACT_DECIMAL = Pattern.compile(
        "-?(?:0|[1-9][0-9]*)(?:\\.[0-9]{1," + MAX_DECIMAL_SCALE + "})?"
    );

    private TelemetryFieldConstraints() {}
}
