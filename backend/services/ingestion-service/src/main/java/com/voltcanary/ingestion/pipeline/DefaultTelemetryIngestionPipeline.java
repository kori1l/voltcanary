package com.voltcanary.ingestion.pipeline;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.ingestion.backpressure.KafkaBackpressureService;
import com.voltcanary.ingestion.canonical.IncomingTelemetryMessage;
import com.voltcanary.ingestion.failure.IngestionFailure;
import com.voltcanary.ingestion.idempotency.IdempotencyService;
import com.voltcanary.ingestion.validation.IngestionValidator;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** The steps of one reading: admit its source, prepare the metrics, publish the event. */
@Service
@RequiredArgsConstructor
public class DefaultTelemetryIngestionPipeline implements TelemetryIngestionPipeline {

    private final KafkaBackpressureService backpressure;
    private final IngestionValidator validator;
    private final SourceAdmission admission;
    private final ReadingPreparation preparation;
    private final ReadingPublication publication;
    private final ReadingOutcomes outcomes;
    private final MeterRegistry meters;

    @Override
    public IngestionResult ingest(IncomingTelemetryMessage message) {
        Timer.Sample sample = Timer.start(meters);
        ReadingOutcome outcome = ReadingOutcome.REJECTED;
        try {
            IngestionResult result = process(message);
            outcome = ReadingOutcome.of(result.outcome());
            return result;
        } catch (RuntimeException failure) {
            outcomes.rejected(message, failure);
            if (failure instanceof IdempotencyService.Unavailable) {
                throw new ApplicationFailure(
                    IngestionFailure.DELIVERY_STATE_UNAVAILABLE,
                    "Telemetry delivery state unavailable; retry the original reading",
                    failure
                );
            }
            throw failure;
        } finally {
            sample.stop(
                Timer.builder("voltcanary.ingestion.processing")
                    .description("Telemetry ingestion processing latency")
                    .tag("outcome", outcome.tag())
                    .register(meters)
            );
        }
    }

    private IngestionResult process(IncomingTelemetryMessage message) {
        backpressure.check();
        validator.validateEnvelope(message);
        AdmittedSource admitted = admission.admit(message);
        IncomingTelemetryMessage reading = preparation.prepare(message, admitted);
        if (reading.metrics().isEmpty()) {
            outcomes.filtered(message, admitted.source());
            return new IngestionResult(IngestionResult.Outcome.FILTERED, null);
        }
        return publication.publish(reading, admitted);
    }
}
