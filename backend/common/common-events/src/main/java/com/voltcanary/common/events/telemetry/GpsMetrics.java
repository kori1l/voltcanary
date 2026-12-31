package com.voltcanary.common.events.telemetry;

import java.util.Map;

/** Geographic envelope invariants shared by ingress and persisted telemetry. */
public final class GpsMetrics {

    public static final String LATITUDE_KEY = "latitude";
    public static final String LONGITUDE_KEY = "longitude";
    private static final String SPEED_KEY = "speedKmh";
    private static final String HEADING_KEY = "headingDeg";
    private static final String IGNITION_KEY = "ignition";
    private static final String FUEL_PERCENT_KEY = "fuelPercent";
    private static final String ODOMETER_KEY = "odometerKm";
    private static final double MIN_SPEED_KMH = 0;
    private static final double MAX_SPEED_KMH = 300;
    private static final double MIN_HEADING_DEGREES = 0;
    private static final double FULL_CIRCLE_DEGREES = 360;
    private static final double IGNITION_OFF = 0;
    private static final double IGNITION_ON = 1;
    private static final double MIN_FUEL_PERCENT = 0;
    private static final double MAX_FUEL_PERCENT = 100;
    private static final double MIN_ODOMETER_KM = 0;
    private static final double MAX_ODOMETER_KM = 10_000_000;

    private GpsMetrics() {}

    public static boolean hasPosition(Map<String, Object> metrics) {
        return (
            metrics != null &&
            (metrics.containsKey(LATITUDE_KEY) || metrics.containsKey(LONGITUDE_KEY))
        );
    }

    public static boolean valid(Map<String, Object> metrics) {
        if (!TransportContext.validMetrics(metrics) || !ConfiguredFields.valid(metrics)) {
            return false;
        }
        if (!hasPosition(metrics)) {
            return true;
        }
        return (
            within(
                metrics.get(LATITUDE_KEY),
                -TelemetryFieldConstraints.MAX_LATITUDE_DEGREES,
                TelemetryFieldConstraints.MAX_LATITUDE_DEGREES,
                false
            ) &&
            within(
                metrics.get(LONGITUDE_KEY),
                -TelemetryFieldConstraints.MAX_LONGITUDE_DEGREES,
                TelemetryFieldConstraints.MAX_LONGITUDE_DEGREES,
                false
            ) &&
            (!metrics.containsKey(SPEED_KEY) ||
                within(metrics.get(SPEED_KEY), MIN_SPEED_KMH, MAX_SPEED_KMH, false)) &&
            (!metrics.containsKey(HEADING_KEY) ||
                within(metrics.get(HEADING_KEY), MIN_HEADING_DEGREES, FULL_CIRCLE_DEGREES, true)) &&
            (!metrics.containsKey(IGNITION_KEY) ||
                (within(metrics.get(IGNITION_KEY), IGNITION_OFF, IGNITION_ON, false) &&
                    ((Number) metrics.get(IGNITION_KEY)).doubleValue() % 1 == 0)) &&
            (!metrics.containsKey(FUEL_PERCENT_KEY) ||
                within(metrics.get(FUEL_PERCENT_KEY), MIN_FUEL_PERCENT, MAX_FUEL_PERCENT, false)) &&
            (!metrics.containsKey(ODOMETER_KEY) ||
                within(metrics.get(ODOMETER_KEY), MIN_ODOMETER_KM, MAX_ODOMETER_KM, false))
        );
    }

    private static boolean within(Object value, double min, double max, boolean exclusiveMax) {
        return (
            value instanceof Number number &&
            Double.isFinite(number.doubleValue()) &&
            number.doubleValue() >= min &&
            (exclusiveMax ? number.doubleValue() < max : number.doubleValue() <= max)
        );
    }
}
