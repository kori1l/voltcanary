package com.voltcanary.ingestion.pipeline;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.events.telemetry.ObservationProvenance;
import com.voltcanary.common.events.telemetry.TelemetryReceivedEvent;
import com.voltcanary.common.web.UsageDenied;
import com.voltcanary.ingestion.backpressure.KafkaBackpressureService;
import com.voltcanary.ingestion.canonical.IncomingTelemetryMessage;
import com.voltcanary.ingestion.config.IngestionProperties;
import com.voltcanary.ingestion.failure.IngestionFailure;
import com.voltcanary.ingestion.idempotency.IdempotencyService;
import com.voltcanary.ingestion.kafka.TelemetryEventPublisher;
import com.voltcanary.ingestion.source.ResolvedSource;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Publishes a reading at most once: reserve the delivery, publish, then complete or release it. */
@Component
@RequiredArgsConstructor
class ReadingPublication {

    private static final String EVENT_VERSION = "v1";
    private static final String PRODUCER = "ingestion-service";

    private final IdempotencyService deliveries;
    private final IngressAllowance allowance;
    private final TelemetryEventPublisher publisher;
    private final KafkaBackpressureService backpressure;
    private final ReadingOutcomes outcomes;
    private final IngestionProperties properties;

    IngestionResult publish(IncomingTelemetryMessage reading, AdmittedSource admitted) {
        ResolvedSource source = admitted.source();
        var reservation = deliveries.reserve(event(reading, admitted));
        if (reservation.status() == IdempotencyService.Status.IN_FLIGHT) {
            throw new ApplicationFailure(
                IngestionFailure.DELIVERY_IN_PROGRESS,
                "Telemetry publication is in progress; retry the original reading"
            );
        }
        if (reservation.status() == IdempotencyService.Status.PUBLISHED) {
            outcomes.duplicate(reading, source);
            return new IngestionResult(IngestionResult.Outcome.DUPLICATE, null);
        }
        UUID eventId = reservation.event().eventId();
        try {
            allowance.require(source, reading, eventId);
            if (properties.isKafkaPublishEnabled()) {
                publisher.publish(reservation.event());
                backpressure.markPublishSuccess();
            }
            deliveries.complete(reservation);
        } catch (RuntimeException failure) {
            release(reservation, failure);
            if (!(failure instanceof UsageDenied)) {
                backpressure.markPublishFailure();
            }
            outcomes.failedPublish(reading, source, eventId, failure);
            throw failure;
        }
        outcomes.accepted(reading, source, eventId);
        return new IngestionResult(IngestionResult.Outcome.ACCEPTED, eventId);
    }

    private void release(IdempotencyService.Reservation reservation, RuntimeException failure) {
        try {
            deliveries.release(reservation);
        } catch (RuntimeException releaseFailure) {
            failure.addSuppressed(releaseFailure);
        }
    }

    private static TelemetryReceivedEvent event(
        IncomingTelemetryMessage reading,
        AdmittedSource admitted
    ) {
        ResolvedSource source = admitted.source();
        return new TelemetryReceivedEvent(
            UUID.randomUUID(),
            source.deviceId(),
            reading.sourceId(),
            reading.occurredAt(),
            reading.metrics(),
            reading.receivedAt(),
            EVENT_VERSION,
            reading.correlationId(),
            PRODUCER,
            source.accountId(),
            reading.occurredAt(),
            admitted.processing(),
            admitted.schemaPin(),
            reading.sourcePosition(),
            new ObservationProvenance(
                source.dataSourceId(),
                source.configVersion(),
                reading.origin().clock(),
                reading.historicalImport()
            )
        );
    }
}
