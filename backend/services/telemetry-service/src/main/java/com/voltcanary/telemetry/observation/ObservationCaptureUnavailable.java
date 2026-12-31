package com.voltcanary.telemetry.observation;

import java.util.Objects;

/** Holds delivery for operator/recovery work. It must never be auto-ACKed as a successful observation. */
public final class ObservationCaptureUnavailable extends RuntimeException {

    private final ObservationFailureCode code;

    public ObservationCaptureUnavailable(ObservationFailureCode code) {
        super(Objects.requireNonNull(code).name());
        this.code = code;
    }

    /**
     * Names the type of the failure for logs. The failure itself is not chained: its text can hold
     * telemetry values, and the root cause of the chain decides how Kafka retries the record.
     */
    public ObservationCaptureUnavailable(ObservationFailureCode code, Throwable failure) {
        super(code.name() + " cause=" + failure.getClass().getSimpleName());
        this.code = code;
    }

    public ObservationFailureCode code() {
        return code;
    }
}
