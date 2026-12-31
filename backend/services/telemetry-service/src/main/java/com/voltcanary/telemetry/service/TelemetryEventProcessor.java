package com.voltcanary.telemetry.service;

import com.voltcanary.common.events.telemetry.GpsMetrics;
import com.voltcanary.common.events.telemetry.TelemetryReceivedEvent;
import com.voltcanary.common.web.ProcessedEventService;
import com.voltcanary.telemetry.domain.QualityFlag;
import com.voltcanary.telemetry.domain.TelemetryMeasurement;
import com.voltcanary.telemetry.domain.TelemetryRejection;
import com.voltcanary.telemetry.event.TelemetryTopics;
import com.voltcanary.telemetry.producer.TelemetryDeadLetterPublisher;
import io.micrometer.core.instrument.Timer;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Slf4j
@RequiredArgsConstructor
public class TelemetryEventProcessor {

    private static final String ACCEPTED = "accepted";
    private static final String DUPLICATE = "duplicate";
    private static final String INVALID = "invalid";

    private final DeviceHistoryDeletion deletions;
    private final ProcessedEventService processedEventService;
    private final TelemetryAdmission admission;
    private final TelemetryInputRecords records;
    private final TelemetryNormalizer normalizer;
    private final AcceptedTelemetry accepted;
    private final TelemetryDeadLetterPublisher deadLetterPublisher;
    private final TelemetryProcessingMetrics metrics;

    public record InputOutcome(int inserted, boolean eligibleForDerived) {
        private static final InputOutcome NOTHING_STORED = new InputOutcome(0, false);
    }

    /** What one step decided, with the outcome under which its latency is recorded. */
    private record Processed(String outcome, InputOutcome input) {}

    @Transactional
    public int process(TelemetryReceivedEvent event) {
        return processInput(event).inserted();
    }

    @Transactional
    public InputOutcome processInput(TelemetryReceivedEvent event) {
        if (event != null && event.deviceId() != null && !deletions.writable(event.deviceId())) {
            return InputOutcome.NOTHING_STORED;
        }
        Timer.Sample sample = metrics.start();
        String outcome = ACCEPTED;
        try {
            metrics.event("consumed", "received");
            Processed processed = processNew(event);
            outcome = processed.outcome();
            return processed.input();
        } finally {
            metrics.stop(sample, outcome);
        }
    }

    private Processed processNew(TelemetryReceivedEvent event) {
        if (
            event != null &&
            !processedEventService.markIfNew(TelemetryTopics.TELEMETRY_RAW_V1, event.eventId())
        ) {
            metrics.event(DUPLICATE, "event_id");
            log.info("Skipped duplicate telemetry eventId={}", event.eventId());
            return new Processed(DUPLICATE, InputOutcome.NOTHING_STORED);
        }
        UUID readingId = UUID.randomUUID();
        Set<QualityFlag> flags = new LinkedHashSet<>();
        records.saveReading(event, readingId);
        if (!admission.hasRequiredFields(event)) {
            flags.add(QualityFlag.MISSING_REQUIRED_FIELD);
            records.saveQuality(event, readingId, flags);
            return reject(event, TelemetryRejection.REQUIRED_FIELDS_INVALID, flags);
        }
        var rejection = admission.check(event, flags);
        if (rejection.isPresent()) {
            records.saveQuality(event, readingId, flags);
            return reject(event, rejection.get(), flags);
        }
        admission.compareWithHistory(event, flags);
        if (flags.contains(QualityFlag.DUPLICATE)) {
            metrics.event(DUPLICATE, "device_source_timestamp");
            if (GpsMetrics.hasPosition(event.metrics())) {
                records.saveQuality(event, readingId, flags);
                return new Processed(ACCEPTED, InputOutcome.NOTHING_STORED);
            }
        }
        List<TelemetryMeasurement> measurements = normalizer.measurements(event, flags);
        records.saveQuality(event, readingId, flags);
        if (flags.contains(QualityFlag.INVALID_TIMESTAMP)) {
            return reject(event, TelemetryRejection.TELEMETRY_VALIDATION_FAILED, flags);
        }
        if (measurements.isEmpty()) {
            return event.processingContext() == null
                ? reject(event, TelemetryRejection.TELEMETRY_VALIDATION_FAILED, flags)
                : new Processed(ACCEPTED, new InputOutcome(0, true));
        }
        return store(event, readingId, measurements, flags);
    }

    private Processed store(
        TelemetryReceivedEvent event,
        UUID readingId,
        List<TelemetryMeasurement> measurements,
        Set<QualityFlag> flags
    ) {
        var stored = accepted.store(event, readingId, measurements, flags);
        metrics.insertedRows(stored.inserted());
        log.info(
            "Processed telemetry eventId={} deviceId={} metricRows={} insertedRows={} qualityFlags={}",
            event.eventId(),
            event.deviceId(),
            measurements.size(),
            stored.inserted(),
            flags
        );
        return new Processed(
            stored.announced() ? ACCEPTED : DUPLICATE,
            new InputOutcome(stored.inserted(), stored.inserted() > 0)
        );
    }

    private Processed reject(
        TelemetryReceivedEvent event,
        TelemetryRejection rejection,
        Set<QualityFlag> flags
    ) {
        deadLetterPublisher.publish(
            event,
            rejection.code(),
            flags.stream().map(QualityFlag::name).toList()
        );
        // A GPS failure is visible by its stored quality flag and is not counted as invalid.
        if (rejection == TelemetryRejection.GPS_VALIDATION_FAILED) {
            return new Processed(ACCEPTED, InputOutcome.NOTHING_STORED);
        }
        metrics.event(INVALID, rejection.code());
        return new Processed(INVALID, InputOutcome.NOTHING_STORED);
    }
}
