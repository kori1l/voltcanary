package com.voltcanary.telemetry.service;

import com.voltcanary.common.events.telemetry.TelemetryReceivedEvent;
import com.voltcanary.telemetry.config.TelemetryValidationProperties;
import com.voltcanary.telemetry.domain.QualityFlag;
import com.voltcanary.telemetry.domain.TelemetryRejection;
import com.voltcanary.telemetry.repository.TelemetryMeasurementRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Decides from the event envelope and the stored history whether an event may be processed. */
@Component
@RequiredArgsConstructor
public class TelemetryAdmission {

    private final TelemetryValidationProperties validationProperties;
    private final PositionProjection positions;
    private final TelemetryIngestionRateLimiter rateLimiter;
    private final TelemetryMeasurementRepository measurementRepository;
    private final Clock clock;

    public boolean hasRequiredFields(TelemetryReceivedEvent event) {
        return (
            event != null &&
            event.deviceId() != null &&
            event.sourceId() != null &&
            !event.sourceId().isBlank() &&
            event.timestamp() != null &&
            event.metrics() != null &&
            !event.metrics().isEmpty()
        );
    }

    /** Adds what it finds to the quality flags, also when the event is rejected. */
    public Optional<TelemetryRejection> check(
        TelemetryReceivedEvent event,
        Set<QualityFlag> flags
    ) {
        checkEnvelope(event, flags);
        if (!positions.valid(event)) {
            flags.add(QualityFlag.INVALID_VALUE);
            return Optional.of(TelemetryRejection.GPS_VALIDATION_FAILED);
        }
        if (!rateLimiter.allow(event.deviceId())) {
            flags.add(QualityFlag.RATE_LIMITED);
            return Optional.of(TelemetryRejection.DEVICE_RATE_LIMIT_EXCEEDED);
        }
        return Optional.empty();
    }

    public void compareWithHistory(TelemetryReceivedEvent event, Set<QualityFlag> flags) {
        if (
            measurementRepository.countByDeviceSourceTimestamp(
                event.deviceId(),
                event.sourceId(),
                event.timestamp()
            ) > 0
        ) {
            flags.add(QualityFlag.DUPLICATE);
        }
        measurementRepository
            .latestTimestamp(event.deviceId())
            .filter(latestTimestamp -> event.timestamp().isBefore(latestTimestamp))
            .ifPresent(ignored -> flags.add(QualityFlag.OUT_OF_ORDER));
    }

    private void checkEnvelope(TelemetryReceivedEvent event, Set<QualityFlag> flags) {
        Instant now = clock.instant();
        Instant reference =
            event.receivedAt() != null && event.receivedAt().isBefore(now)
                ? event.receivedAt()
                : now;
        if (event.timestamp().isAfter(reference.plus(validationProperties.getMaxFutureSkew()))) {
            flags.add(QualityFlag.INVALID_TIMESTAMP);
        }
        if (event.timestamp().isBefore(now.minus(validationProperties.getMaxPastAge()))) {
            flags.add(
                isBackfillSource(event.sourceId())
                    ? QualityFlag.BACKFILL
                    : QualityFlag.INVALID_TIMESTAMP
            );
        }
        if (event.metrics().size() > validationProperties.getMaxMetricsPerEvent()) {
            flags.add(QualityFlag.INVALID_VALUE);
        }
    }

    private boolean isBackfillSource(String sourceId) {
        return validationProperties
            .getBackfillSourcePrefixes()
            .stream()
            .anyMatch(sourceId::startsWith);
    }
}
