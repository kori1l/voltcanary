package com.voltcanary.telemetry.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.events.telemetry.ConfiguredFields;
import com.voltcanary.common.events.telemetry.TelemetryReceivedEvent;
import com.voltcanary.common.events.telemetry.TransportContext;
import com.voltcanary.telemetry.domain.MetricCatalog;
import com.voltcanary.telemetry.domain.QualityFlag;
import com.voltcanary.telemetry.domain.TelemetryQualityFlag;
import com.voltcanary.telemetry.domain.TelemetryReading;
import com.voltcanary.telemetry.repository.TelemetryQualityFlagRepository;
import com.voltcanary.telemetry.repository.TelemetryReadingRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Keeps the received event and what validation found in it, also for a rejected event. */
@Component
@RequiredArgsConstructor
public class TelemetryInputRecords {

    private static final String UNREADABLE_METRICS_JSON = "{}";

    private final TelemetryReadingRepository readingRepository;
    private final TelemetryQualityFlagRepository qualityFlagRepository;
    private final MetricCatalog metricCatalog;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public void saveReading(TelemetryReceivedEvent event, UUID readingId) {
        if (event == null || event.deviceId() == null || event.timestamp() == null) {
            return;
        }
        Instant receivedAt = event.receivedAt() == null ? clock.instant() : event.receivedAt();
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

    public void saveQuality(
        TelemetryReceivedEvent event,
        UUID readingId,
        Collection<QualityFlag> flags
    ) {
        if (event == null || event.deviceId() == null) {
            return;
        }
        Instant createdAt = clock.instant();
        qualityFlagRepository.saveAll(
            event.accountId(),
            flags
                .stream()
                .map(flag ->
                    new TelemetryQualityFlag(
                        UUID.randomUUID(),
                        readingId,
                        event.deviceId(),
                        flag,
                        messageFor(flag),
                        createdAt
                    )
                )
                .toList()
        );
    }

    private String toJson(Map<String, Object> metrics) {
        try {
            return objectMapper.writeValueAsString(metrics);
        } catch (JsonProcessingException exception) {
            return UNREADABLE_METRICS_JSON;
        }
    }

    private Map<String, Object> sanitizedMetrics(Map<String, Object> metrics) {
        Map<String, Object> sanitized = new LinkedHashMap<>();
        if (metrics == null) {
            return sanitized;
        }
        for (var entry : metrics.entrySet()) {
            if (
                metricCatalog.isSupported(entry.getKey()) ||
                (ConfiguredFields.KEY.equals(entry.getKey()) && ConfiguredFields.valid(metrics)) ||
                (TelemetryNormalizer.TRANSPORT_KEY.equals(entry.getKey()) &&
                    TransportContext.validMetrics(metrics))
            ) {
                sanitized.put(entry.getKey(), entry.getValue());
            }
        }
        return sanitized;
    }

    private String messageFor(QualityFlag flag) {
        return switch (flag) {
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
}
