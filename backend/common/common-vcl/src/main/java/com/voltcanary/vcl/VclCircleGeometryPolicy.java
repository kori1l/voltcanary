package com.voltcanary.vcl;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.regex.Pattern;

/** Shared WGS84 circle geometry bounds; lifecycle and snapshot quotas belong to their owners. */
public final class VclCircleGeometryPolicy {

    public static final double MAX_LONGITUDE = 180;
    public static final double MAX_LATITUDE = 90;
    public static final BigDecimal MAX_RADIUS_METRES = new BigDecimal("20100000");
    public static final int MAX_RADIUS_CHARACTERS = 32;
    public static final int MAX_RADIUS_DECIMAL_PLACES = 12;
    public static final Pattern RADIUS_PATTERN = Pattern.compile(
        String.format(
            Locale.ROOT,
            "(?:0|[1-9][0-9]*)(?:\\.[0-9]{1,%d})?",
            MAX_RADIUS_DECIMAL_PLACES
        )
    );

    private VclCircleGeometryPolicy() {}
}
