package com.voltcanary.telemetry.domain;

import com.voltcanary.common.events.telemetry.TransportContext;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** One accepted position with the values that arrived with it. */
public record PositionPoint(
    Instant recordedAt,
    Instant receivedAt,
    double latitude,
    double longitude,
    Double speedKmh,
    Double headingDeg,
    List<String> quality,
    Double ignition,
    Double fuelPercent,
    Double odometerKm,
    TransportContext transport,
    Map<String, Map<String, Object>> fields
) {
    public PositionPoint(
        Instant recordedAt,
        Instant receivedAt,
        double latitude,
        double longitude,
        Double speedKmh,
        Double headingDeg,
        List<String> quality,
        Double ignition,
        Double fuelPercent,
        Double odometerKm,
        TransportContext transport
    ) {
        this(
            recordedAt,
            receivedAt,
            latitude,
            longitude,
            speedKmh,
            headingDeg,
            quality,
            ignition,
            fuelPercent,
            odometerKm,
            transport,
            Map.of()
        );
    }

    public PositionPoint(
        Instant recordedAt,
        Instant receivedAt,
        double latitude,
        double longitude,
        Double speedKmh,
        Double headingDeg,
        List<String> quality,
        Double ignition,
        Double fuelPercent,
        Double odometerKm
    ) {
        this(
            recordedAt,
            receivedAt,
            latitude,
            longitude,
            speedKmh,
            headingDeg,
            quality,
            ignition,
            fuelPercent,
            odometerKm,
            null
        );
    }

    public PositionPoint(
        Instant recordedAt,
        Instant receivedAt,
        double latitude,
        double longitude,
        Double speedKmh,
        Double headingDeg,
        List<String> quality
    ) {
        this(
            recordedAt,
            receivedAt,
            latitude,
            longitude,
            speedKmh,
            headingDeg,
            quality,
            null,
            null,
            null
        );
    }
}
