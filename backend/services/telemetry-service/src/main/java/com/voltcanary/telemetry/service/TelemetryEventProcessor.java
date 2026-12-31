package com.voltcanary.telemetry.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.events.telemetry.TelemetryReceivedEvent;
import com.voltcanary.common.events.telemetry.TelemetryValidatedEvent;
import com.voltcanary.common.web.ProcessedEventService;
import com.voltcanary.telemetry.config.TelemetryValidationProperties;
import com.voltcanary.telemetry.domain.QualityFlag;
import com.voltcanary.telemetry.domain.TelemetryMeasurement;
import com.voltcanary.telemetry.domain.TelemetryQualityFlag;
import com.voltcanary.telemetry.domain.TelemetryReading;
import com.voltcanary.telemetry.producer.TelemetryDeadLetterPublisher;
import com.voltcanary.telemetry.producer.TelemetryValidatedPublisher;
import com.voltcanary.telemetry.repository.TelemetryMeasurementRepository;
import com.voltcanary.telemetry.repository.TelemetryQualityFlagRepository;
import com.voltcanary.telemetry.repository.TelemetryReadingRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Slf4j
@RequiredArgsConstructor
public class TelemetryEventProcessor {

    private final TelemetryMeasurementRepository measurementRepository;
    private final TelemetryReadingRepository readingRepository;
    private final TelemetryQualityFlagRepository qualityFlagRepository;
    private final TelemetryValidatedPublisher validatedPublisher;
    private final TelemetryDeadLetterPublisher deadLetterPublisher;
    private final MetricCatalog metricCatalog;
    private final TelemetryValidationProperties validationProperties;
    private final TelemetryIngestionRateLimiter rateLimiter;
    private final ProcessedEventService processedEventService;
    private final ObjectMapper objectMapper;
    private final MeterRegistry meterRegistry;
    private final PositionProjection positions;
    private final DeviceHistoryDeletion deletions;

    public record InputOutcome(int inserted, boolean eligibleForDerived) {}

    @Transactional
    public int process(TelemetryReceivedEvent event) {
        return processInput(event).inserted();
    }

    @Transactional
    public InputOutcome processInput(TelemetryReceivedEvent event) {
        if (
            event != null && event.deviceId() != null && !deletions.writable(event.deviceId())
        ) return new InputOutcome(0, false);
        Timer.Sample sample = Timer.start(meterRegistry);
        String outcome = "accepted";
        List<String> qualityFlags = new ArrayList<>();
        UUID readingId = UUID.randomUUID();
        int inserted = 0;
        try {
            increment("consumed", "received");
            if (
                event != null &&
                !processedEventService.markIfNew("telemetry.raw.v1", event.eventId())
            ) {
                increment("duplicate", "event_id");
                outcome = "duplicate";
                log.info("Skipped duplicate telemetry eventId={}", event.eventId());
                return new InputOutcome(0, false);
            }
            validateRequiredFields(event, qualityFlags);
            persistReading(event, readingId);
            if (!qualityFlags.isEmpty()) {
                persistQualityFlags(readingId, event, qualityFlags);
                deadLetterPublisher.publish(event, "required_fields_invalid", qualityFlags);
                increment("invalid", "required_fields_invalid");
                outcome = "invalid";
                return new InputOutcome(0, false);
            }

            validateEnvelope(event, qualityFlags);
            if (!positions.valid(event)) {
                addQualityFlag(qualityFlags, QualityFlag.INVALID_VALUE);
                persistQualityFlags(readingId, event, qualityFlags);
                deadLetterPublisher.publish(event, "gps_validation_failed", qualityFlags);
                return new InputOutcome(0, false);
            }
            if (!rateLimiter.allow(event.deviceId())) {
                addQualityFlag(qualityFlags, QualityFlag.RATE_LIMITED);
                persistQualityFlags(readingId, event, qualityFlags);
                deadLetterPublisher.publish(event, "device_rate_limit_exceeded", qualityFlags);
                increment("invalid", "device_rate_limit_exceeded");
                outcome = "invalid";
                return new InputOutcome(0, false);
            }
            if (
                measurementRepository.countByDeviceSourceTimestamp(
                    event.deviceId(),
                    event.sourceId(),
                    event.timestamp()
                ) > 0
            ) {
                addQualityFlag(qualityFlags, QualityFlag.DUPLICATE);
                increment("duplicate", "device_source_timestamp");
            }
            measurementRepository
                .latestTimestamp(event.deviceId())
                .filter(latestTimestamp -> event.timestamp().isBefore(latestTimestamp))
                .ifPresent(ignored -> addQualityFlag(qualityFlags, QualityFlag.OUT_OF_ORDER));

            if (
                com.voltcanary.common.events.telemetry.GpsMetrics.hasPosition(event.metrics()) &&
                qualityFlags.contains(QualityFlag.DUPLICATE.name())
            ) {
                persistQualityFlags(readingId, event, qualityFlags);
                return new InputOutcome(0, false);
            }
            List<TelemetryMeasurement> measurements = normalize(event, qualityFlags);
            persistQualityFlags(readingId, event, qualityFlags);
            if (measurements.isEmpty() || hasRejectingEnvelopeQuality(qualityFlags)) {
                if (
                    event.processingContext() != null &&
                    measurements.isEmpty() &&
                    !hasRejectingEnvelopeQuality(qualityFlags)
                ) {
                    return new InputOutcome(0, true);
                }
                deadLetterPublisher.publish(event, "telemetry_validation_failed", qualityFlags);
                increment("invalid", "telemetry_validation_failed");
                outcome = "invalid";
                return new InputOutcome(0, false);
            }
            var observation = event.observation();
            boolean historical = qualityFlags.contains(QualityFlag.BACKFILL.name()) ||
                (event.processingContext() != null && event.processingContext().historicalImport()) ||
                (observation != null && observation.historicalImport());
            if (observation != null && historical && !observation.historicalImport()) {
                observation = new com.voltcanary.common.events.telemetry.ObservationProvenance(
                    observation.dataSourceId(), observation.configVersion(), observation.clock(), true
                );
            }
            inserted = measurementRepository.insertAll(event.accountId(), measurements, observation);
            meterRegistry
                .counter("voltcanary.telemetry.rows", "outcome", "inserted")
                .increment(inserted);
            if (inserted > 0) {
                positions.accepted(event, readingId, qualityFlags);
            }
            if (
                inserted > 0 &&
                !historical &&
                !numericMetrics(event.metrics()).isEmpty()
            ) {
                Instant validatedAt = Instant.now();
                validatedPublisher.publish(
                    new TelemetryValidatedEvent(
                        UUID.randomUUID(),
                        event.deviceId(),
                        event.sourceId(),
                        event.timestamp(),
                        numericMetrics(event.metrics()),
                        qualityFlags.isEmpty() ? List.of(QualityFlag.OK.name()) : qualityFlags,
                        validatedAt,
                        "v1",
                        event.correlationId(),
                        "telemetry-service",
                        event.accountId(),
                        validatedAt
                    ),
                    readingId
                );
            } else {
                outcome = "duplicate";
            }
            log.info(
                "Processed telemetry eventId={} deviceId={} metricRows={} insertedRows={} qualityFlags={}",
                event.eventId(),
                event.deviceId(),
                measurements.size(),
                inserted,
                qualityFlags
            );
            return new InputOutcome(inserted, inserted > 0);
        } finally {
            sample.stop(
                Timer.builder("voltcanary.telemetry.processing")
                    .description("Telemetry event processing latency")
                    .tag("outcome", outcome)
                    .register(meterRegistry)
            );
        }
    }

    private List<TelemetryMeasurement> normalize(
        TelemetryReceivedEvent event,
        List<String> qualityFlags
    ) {
        Instant createdAt = Instant.now();
        Instant receivedAt = event.receivedAt() == null ? createdAt : event.receivedAt();
        List<TelemetryMeasurement> measurements = new ArrayList<>();
        for (var entry : event.metrics().entrySet()) {
            if (
                "transport".equals(entry.getKey()) || "configuredFields".equals(entry.getKey())
            ) continue; // context is projected with GPS, not numeric analytics
            String metricName = entry.getKey();
            MetricCatalog.MetricDefinition definition = metricCatalog.find(metricName).orElse(null);
            if (definition == null) {
                addQualityFlag(qualityFlags, QualityFlag.INVALID_VALUE);
                increment("invalid_metric", "unsupported_metric");
                continue;
            }
            if (!(entry.getValue() instanceof Number number)) {
                addQualityFlag(qualityFlags, QualityFlag.INVALID_VALUE);
                increment("invalid_metric", "non_numeric");
                continue;
            }
            double value = number.doubleValue();
            if (Double.isNaN(value) || Double.isInfinite(value)) {
                addQualityFlag(qualityFlags, QualityFlag.INVALID_VALUE);
                increment("invalid_metric", "non_finite");
                continue;
            }
            if (!definition.accepts(value)) {
                addQualityFlag(qualityFlags, QualityFlag.OUT_OF_RANGE);
                increment("invalid_metric", "out_of_range");
                continue;
            }
            measurements.add(
                new TelemetryMeasurement(
                    event.deviceId(),
                    event.sourceId(),
                    event.timestamp(),
                    metricName,
                    value,
                    definition.unit(),
                    QualityFlag.OK,
                    receivedAt,
                    createdAt
                )
            );
        }
        for (var entry : com.voltcanary.common.events.telemetry.ConfiguredFields.values(
            event.metrics()
        ).entrySet()) {
            var field = entry.getValue();
            boolean state = "boolean".equals(field.get("type"));
            if (
                (!state && !"number".equals(field.get("type"))) ||
                event.metrics().containsKey(entry.getKey())
            ) continue;
            measurements.add(
                new TelemetryMeasurement(
                    event.deviceId(),
                    event.sourceId(),
                    event.timestamp(),
                    entry.getKey(),
                    state
                        ? Boolean.TRUE.equals(field.get("value"))
                            ? 1
                            : 0
                        : ((Number) field.get("value")).doubleValue(),
                    state ? "boolean" : (String) field.get("unit"),
                    QualityFlag.OK,
                    receivedAt,
                    createdAt
                )
            );
        }
        return measurements;
    }

    private Map<String, Object> numericMetrics(Map<String, Object> metrics) {
        Map<String, Object> numeric = new LinkedHashMap<>();
        for (var entry : metrics.entrySet()) {
            if (entry.getValue() instanceof Number && metricCatalog.isSupported(entry.getKey())) {
                numeric.put(entry.getKey(), entry.getValue());
            }
        }
        return numeric;
    }

    private void validateRequiredFields(TelemetryReceivedEvent event, List<String> qualityFlags) {
        if (
            event == null ||
            event.deviceId() == null ||
            event.sourceId() == null ||
            event.sourceId().isBlank() ||
            event.timestamp() == null ||
            event.metrics() == null ||
            event.metrics().isEmpty()
        ) {
            addQualityFlag(qualityFlags, QualityFlag.MISSING_REQUIRED_FIELD);
        }
    }

    private void validateEnvelope(TelemetryReceivedEvent event, List<String> qualityFlags) {
        Instant now = Instant.now();
        Instant reference = event.receivedAt() != null && event.receivedAt().isBefore(now)
            ? event.receivedAt() : now;
        if (event.timestamp().isAfter(reference.plus(validationProperties.getMaxFutureSkew()))) {
            addQualityFlag(qualityFlags, QualityFlag.INVALID_TIMESTAMP);
        }
        if (event.timestamp().isBefore(now.minus(validationProperties.getMaxPastAge()))) {
            if (isBackfillSource(event.sourceId())) {
                addQualityFlag(qualityFlags, QualityFlag.BACKFILL);
            } else {
                addQualityFlag(qualityFlags, QualityFlag.INVALID_TIMESTAMP);
            }
        }
        if (event.metrics().size() > validationProperties.getMaxMetricsPerEvent()) {
            addQualityFlag(qualityFlags, QualityFlag.INVALID_VALUE);
        }
    }

    private boolean isBackfillSource(String sourceId) {
        if (sourceId == null || sourceId.isBlank()) {
            return false;
        }
        return validationProperties
            .getBackfillSourcePrefixes()
            .stream()
            .anyMatch(sourceId::startsWith);
    }

    private void persistReading(TelemetryReceivedEvent event, UUID readingId) {
        if (event == null || event.deviceId() == null || event.timestamp() == null) {
            return;
        }
        Instant receivedAt = event.receivedAt() == null ? Instant.now() : event.receivedAt();
        readingRepository.save(
            event.accountId(),
            new TelemetryReading(
                readingId,
                event.deviceId(),
                event.sourceId(),
                event.timestamp(),
                receivedAt,
                toJson(sanitizedMetrics(event.metrics()))
            )
        );
    }

    private void persistQualityFlags(UUID readingId, TelemetryReceivedEvent event, List<String> qualityFlags) {
        UUID deviceId = event.deviceId();
        if (deviceId == null || qualityFlags.isEmpty()) {
            return;
        }
        Instant createdAt = Instant.now();
        qualityFlags
            .stream()
            .distinct()
            .map(flag ->
                new TelemetryQualityFlag(
                    UUID.randomUUID(),
                    readingId,
                    deviceId,
                    QualityFlag.valueOf(flag),
                    messageFor(flag),
                    createdAt
                )
            )
            .forEach(flag -> qualityFlagRepository.save(event.accountId(), flag));
    }

    private boolean hasRejectingEnvelopeQuality(List<String> qualityFlags) {
        return (
            qualityFlags.contains(QualityFlag.MISSING_REQUIRED_FIELD.name()) ||
            qualityFlags.contains(QualityFlag.INVALID_TIMESTAMP.name())
        );
    }

    private void addQualityFlag(List<String> qualityFlags, QualityFlag flag) {
        if (!qualityFlags.contains(flag.name())) {
            qualityFlags.add(flag.name());
        }
    }

    private void increment(String metric, String outcome) {
        meterRegistry
            .counter("voltcanary.telemetry.events", "metric", metric, "outcome", outcome)
            .increment();
    }

    private String toJson(Map<String, Object> metrics) {
        try {
            return objectMapper.writeValueAsString(metrics == null ? Map.of() : metrics);
        } catch (JsonProcessingException exception) {
            return "{}";
        }
    }

    private String messageFor(String flag) {
        return switch (QualityFlag.valueOf(flag)) {
            case MISSING_REQUIRED_FIELD -> "Telemetry event is missing deviceId, sourceId, timestamp, or metrics.";
            case INVALID_TIMESTAMP -> "Telemetry timestamp is outside the accepted ingestion window.";
            case INVALID_VALUE -> "Telemetry event contains unsupported or non-finite metric values.";
            case OUT_OF_RANGE -> "Telemetry event contains metric values outside the configured range.";
            case DUPLICATE -> "Telemetry event duplicates an already persisted device/source/timestamp.";
            case BACKFILL -> "Historical telemetry import accepted without realtime validated-event publishing.";
            case RATE_LIMITED -> "Telemetry event exceeded the per-device processing rate limit.";
            default -> "Telemetry quality flag recorded.";
        };
    }

    private Map<String, Object> sanitizedMetrics(Map<String, Object> metrics) {
        Map<String, Object> sanitized = new LinkedHashMap<>();
        if (metrics == null) {
            return sanitized;
        }
        for (var entry : metrics.entrySet()) {
            if (
                metricCatalog.isSupported(entry.getKey()) ||
                ("configuredFields".equals(entry.getKey()) &&
                    com.voltcanary.common.events.telemetry.ConfiguredFields.valid(metrics)) ||
                ("transport".equals(entry.getKey()) &&
                    com.voltcanary.common.events.telemetry.TransportContext.validMetrics(metrics))
            ) {
                sanitized.put(entry.getKey(), entry.getValue());
            }
        }
        return sanitized;
    }
}
