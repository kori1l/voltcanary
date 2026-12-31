package com.voltcanary.common.events.analytics;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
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
        @JsonProperty(required = true) @JsonSetter(nulls = Nulls.FAIL) boolean exceeded
    ) {}

    public ThresholdWindowEvent {
        Objects.requireNonNull(eventId);
        Objects.requireNonNull(deviceId);
        Objects.requireNonNull(ruleId);
        observations = List.copyOf(observations);
        Instant previous = null;
        for (var observation : observations) {
            Objects.requireNonNull(observation.at());
            if (previous != null && !observation.at().isAfter(previous)) {
                throw new IllegalArgumentException();
            }
            previous = observation.at();
        }
    }
}
