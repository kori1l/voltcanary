package com.voltcanary.telemetry.service;

import com.voltcanary.common.events.telemetry.ObservationProvenance;
import com.voltcanary.common.events.telemetry.TelemetryReceivedEvent;
import com.voltcanary.common.events.telemetry.TelemetryValidatedEvent;
import com.voltcanary.telemetry.domain.QualityFlag;
import com.voltcanary.telemetry.domain.TelemetryMeasurement;
import com.voltcanary.telemetry.producer.TelemetryValidatedPublisher;
import com.voltcanary.telemetry.repository.TelemetryMeasurementRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Stores accepted measurements with their position and announces live values. */
@Component
@RequiredArgsConstructor
public class AcceptedTelemetry {

    private static final String VALIDATED_EVENT_VERSION = "v1";
    private static final String PRODUCER = "telemetry-service";

    /** @param announced true when a validated event was written for other services */
    public record Outcome(int inserted, boolean announced) {}

    private final TelemetryMeasurementRepository measurementRepository;
    private final PositionProjection positions;
    private final TelemetryNormalizer normalizer;
    private final TelemetryValidatedPublisher validatedPublisher;
    private final Clock clock;

    public Outcome store(
        TelemetryReceivedEvent event,
        UUID readingId,
        List<TelemetryMeasurement> measurements,
        Set<QualityFlag> flags
    ) {
        boolean historical =
            flags.contains(QualityFlag.BACKFILL) ||
            (event.processingContext() != null && event.processingContext().historicalImport()) ||
            (event.observation() != null && event.observation().historicalImport());
        int inserted = measurementRepository.insertAll(
            event.accountId(),
            measurements,
            provenance(event.observation(), historical)
        );
        if (inserted > 0) {
            positions.accepted(event, readingId, flags);
        }
        Map<String, Object> numeric = normalizer.numericMetrics(event);
        boolean announced = inserted > 0 && !historical && !numeric.isEmpty();
        if (announced) {
            validatedPublisher.publish(validated(event, numeric, flags), readingId);
        }
        return new Outcome(inserted, announced);
    }

    private static ObservationProvenance provenance(
        ObservationProvenance observation,
        boolean historical
    ) {
        if (observation == null || !historical || observation.historicalImport()) {
            return observation;
        }
        return new ObservationProvenance(
            observation.dataSourceId(),
            observation.configVersion(),
            observation.clock(),
            true
        );
    }

    private TelemetryValidatedEvent validated(
        TelemetryReceivedEvent event,
        Map<String, Object> numeric,
        Set<QualityFlag> flags
    ) {
        Instant validatedAt = clock.instant();
        return new TelemetryValidatedEvent(
            UUID.randomUUID(),
            event.deviceId(),
            event.sourceId(),
            event.timestamp(),
            numeric,
            (flags.isEmpty() ? Set.of(QualityFlag.OK) : flags)
                .stream()
                .map(QualityFlag::name)
                .toList(),
            validatedAt,
            VALIDATED_EVENT_VERSION,
            event.correlationId(),
            PRODUCER,
            event.accountId(),
            validatedAt
        );
    }
}
