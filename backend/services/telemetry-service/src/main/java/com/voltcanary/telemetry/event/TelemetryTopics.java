package com.voltcanary.telemetry.event;

public final class TelemetryTopics {

    public static final String TELEMETRY_RAW_V1 = "telemetry.raw.v1";
    public static final String TELEMETRY_VALIDATED_V1 = "telemetry.validated.v1";
    public static final String TELEMETRY_RAW_DLQ_V1 = "telemetry.raw.dlq.v1";
    public static final String MEASUREMENTS_ACCEPTED_V1 = "telemetry.measurements.accepted.v1";

    private TelemetryTopics() {}
}
