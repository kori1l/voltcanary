package com.voltcanary.telemetry.observation;

/** Durable receipt lifecycle; capture outcomes such as REPLAY are a separate contract. */
public enum ObservationInputStatus {
    PENDING,
    ACCEPTED,
}
