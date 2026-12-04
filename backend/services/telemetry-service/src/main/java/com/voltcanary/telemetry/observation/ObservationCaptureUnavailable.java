package com.voltcanary.telemetry.observation;

/** Holds delivery for operator/recovery work. It must never be auto-ACKed as a successful observation. */
public final class ObservationCaptureUnavailable extends RuntimeException {

    private final ObservationFailureCode code;

    public ObservationCaptureUnavailable(ObservationFailureCode code) {
        super(java.util.Objects.requireNonNull(code).name());
        this.code = code;
    }

    public ObservationFailureCode code() {
        return code;
    }
}
