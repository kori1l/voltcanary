package com.voltcanary.ingestion.pipeline;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.ingestion.audit.IngestionAuditService;
import com.voltcanary.ingestion.canonical.IncomingTelemetryMessage;
import com.voltcanary.ingestion.source.ResolvedSource;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** Counts and audits the end of every reading. */
@Component
@RequiredArgsConstructor
@Slf4j
class ReadingOutcomes {

    private static final String FILTERED_BY_SOURCE = "source_policy";

    private final IngestionAuditService audit;
    private final MeterRegistry meters;

    void accepted(IncomingTelemetryMessage reading, ResolvedSource source, UUID eventId) {
        count(ReadingOutcome.ACCEPTED);
        meters.counter("voltcanary.ingestion.metrics").increment(reading.metrics().size());
        log.info(
            "Accepted telemetry reading correlationId={} eventId={} deviceId={} sourceId={}" +
                " protocol={} metricCount={}",
            reading.correlationId(),
            eventId,
            source.deviceId(),
            reading.sourceId(),
            reading.origin().protocol(),
            reading.metrics().size()
        );
        record(
            ReadingOutcome.ACCEPTED,
            ReadingOutcome.ACCEPTED.tag(),
            reading,
            source.deviceId(),
            eventId
        );
    }

    void duplicate(IncomingTelemetryMessage reading, ResolvedSource source) {
        count(ReadingOutcome.DUPLICATE);
        record(
            ReadingOutcome.DUPLICATE,
            ReadingOutcome.DUPLICATE.tag(),
            reading,
            source.deviceId(),
            null
        );
        log.info(
            "Ignoring duplicate telemetry reading correlationId={} deviceId={}" +
                " sourceId={} timestamp={}",
            reading.correlationId(),
            source.deviceId(),
            reading.sourceId(),
            reading.occurredAt()
        );
    }

    void filtered(IncomingTelemetryMessage message, ResolvedSource source) {
        count(ReadingOutcome.FILTERED);
        record(ReadingOutcome.FILTERED, FILTERED_BY_SOURCE, message, source.deviceId(), null);
    }

    /** The reading is rejected as well, so only {@link #rejected} counts it. */
    void failedPublish(
        IncomingTelemetryMessage reading,
        ResolvedSource source,
        UUID eventId,
        RuntimeException failure
    ) {
        record(
            ReadingOutcome.FAILED_PUBLISH,
            auditReason(failure),
            reading,
            source.deviceId(),
            eventId
        );
    }

    void rejected(IncomingTelemetryMessage message, RuntimeException failure) {
        count(ReadingOutcome.REJECTED);
        record(
            ReadingOutcome.REJECTED,
            auditReason(failure),
            message,
            message == null ? null : message.deviceId(),
            null
        );
    }

    private void count(ReadingOutcome outcome) {
        meters.counter("voltcanary.ingestion.readings", "outcome", outcome.tag()).increment();
    }

    private void record(
        ReadingOutcome outcome,
        String reason,
        IncomingTelemetryMessage message,
        UUID deviceId,
        UUID eventId
    ) {
        audit.record(
            outcome.tag(),
            reason,
            message == null ? null : message.correlationId(),
            deviceId,
            message == null ? null : message.sourceId(),
            eventId
        );
    }

    /** The code names the situation; other failures give only their type, never their text. */
    private static String auditReason(RuntimeException failure) {
        return failure instanceof ApplicationFailure expected
            ? expected.code().name()
            : failure.getClass().getSimpleName();
    }
}
