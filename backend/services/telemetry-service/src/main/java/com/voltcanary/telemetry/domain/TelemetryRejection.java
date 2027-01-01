package com.voltcanary.telemetry.domain;

/** Why an input event is not stored as measurements. The code is written to dead-letter events. */
public enum TelemetryRejection {
    REQUIRED_FIELDS_INVALID("required_fields_invalid"),
    GPS_VALIDATION_FAILED("gps_validation_failed"),
    DEVICE_RATE_LIMIT_EXCEEDED("device_rate_limit_exceeded"),
    TELEMETRY_VALIDATION_FAILED("telemetry_validation_failed");

    private final String code;

    TelemetryRejection(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
}
