package com.voltcanary.ingestion.pipeline;

import com.voltcanary.ingestion.abuse.IngestionRateLimiter;
import com.voltcanary.ingestion.canonical.IncomingTelemetryMessage;
import com.voltcanary.ingestion.normalization.PayloadNormalizer;
import com.voltcanary.ingestion.source.SourceProcessingProjection;
import com.voltcanary.ingestion.validation.IngestionValidator;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Turns the submitted fields into the canonical metrics of the source and checks them. */
@Component
@RequiredArgsConstructor
class ReadingPreparation {

    /** Tells telemetry that a processed source sent none of its configured fields. */
    private static final Map<String, Object> NO_CONFIGURED_FIELDS = Map.of(
        "configuredFields",
        Map.of()
    );

    private final PayloadNormalizer normalizer;
    private final SourceProcessingProjection processing;
    private final IngestionRateLimiter rateLimiter;
    private final IngestionValidator validator;

    /** The result has no metrics when the source policy filters every field. */
    IncomingTelemetryMessage prepare(IncomingTelemetryMessage message, AdmittedSource admitted) {
        boolean processed = admitted.processing() != null;
        IncomingTelemetryMessage reading = normalizer.normalize(
            message,
            admitted.source().mapping()
        );
        if (processed && reading.metrics().isEmpty()) {
            reading = new IncomingTelemetryMessage(
                reading.sourceId(),
                reading.deviceId(),
                reading.accountId(),
                reading.occurredAt(),
                reading.receivedAt(),
                NO_CONFIGURED_FIELDS,
                reading.origin(),
                reading.context(),
                reading.historicalImport(),
                message.sourcePosition()
            );
        }
        processing.validateInputs(admitted.source(), reading.metrics(), admitted.processing());
        rateLimiter.check(reading, admitted.source());
        if (!reading.metrics().isEmpty()) {
            validator.validate(reading, processed);
        }
        return reading;
    }
}
