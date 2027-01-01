package com.voltcanary.telemetry.service;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.telemetry.config.TelemetryValidationProperties;
import com.voltcanary.telemetry.domain.TelemetryFailure;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** The time range a history read may cover. */
@Component
@RequiredArgsConstructor
public class TelemetryReadWindow {

    public record Range(Instant from, Instant to) {}

    private final TelemetryValidationProperties validationProperties;
    private final Clock clock;

    /** A missing end is now. A missing start is the longest accepted range before the end. */
    public Range resolve(Instant from, Instant to) {
        Instant end = to == null ? clock.instant() : to;
        Instant start = from == null ? end.minus(validationProperties.getMaxChartRange()) : from;
        requireAccepted(start, end);
        return new Range(start, end);
    }

    public void requireAccepted(Instant from, Instant to) {
        if (from.isAfter(to)) {
            throw new ApplicationFailure(
                TelemetryFailure.READ_RANGE_INVALID,
                "from must be before to"
            );
        }
        if (Duration.between(from, to).compareTo(validationProperties.getMaxChartRange()) > 0) {
            throw new ApplicationFailure(
                TelemetryFailure.READ_RANGE_INVALID,
                "Telemetry query range exceeds configured limit"
            );
        }
    }
}
