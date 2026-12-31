package com.voltcanary.common.events.analytics;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Ordered changes in an evaluated device threshold, followed by the last observation. */
public record ThresholdWindowEvent(
    UUID eventId,
    UUID deviceId,
    UUID ruleId,
    int ruleVersion,
    List<Observation> observations
) {
    public static final String TOPIC = "threshold.window.v1";
    public static final String AUTO_RECOVERY = "autoRecovery";
    /** Seconds for which every reading must stay outside the limit before an alert opens. */
    public static final String OPENING_DELAY_SECONDS = "openingDelaySeconds";
    /** Stays well inside the default 24-hour evaluation window. */
    public static final int MAX_OPENING_DELAY_SECONDS = 21_600;

    public record Observation(
        Instant at,
        @com.fasterxml.jackson.annotation.JsonProperty(required = true)
        @com.fasterxml.jackson.annotation.JsonSetter(
            nulls = com.fasterxml.jackson.annotation.Nulls.FAIL
        )
        boolean exceeded
    ) {}

    public ThresholdWindowEvent {
        java.util.Objects.requireNonNull(eventId);
        java.util.Objects.requireNonNull(deviceId);
        java.util.Objects.requireNonNull(ruleId);
        observations = List.copyOf(observations);
        Instant previous = null;
        for (var observation : observations) {
            java.util.Objects.requireNonNull(observation.at());
            if (previous != null && !observation.at().isAfter(previous)) {
                throw new IllegalArgumentException();
            }
            previous = observation.at();
        }
    }
}
