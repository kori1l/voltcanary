package com.voltcanary.telemetry.service;

import com.voltcanary.common.events.telemetry.TelemetryValidatedEvent;
import com.voltcanary.telemetry.config.TelemetryReconciliationProperties;
import com.voltcanary.telemetry.config.TelemetryValidationProperties;
import com.voltcanary.telemetry.domain.MetricCatalog;
import com.voltcanary.telemetry.domain.QualityFlag;
import com.voltcanary.telemetry.producer.TelemetryValidatedPublisher;
import com.voltcanary.telemetry.repository.ValidatedReconciliationRepository;
import com.voltcanary.telemetry.repository.ValidatedReconciliationRepository.CandidateReading;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
@Slf4j
public class TelemetryValidatedReconciliationService {

    private static final List<QualityFlag> NO_QUALITY_PROBLEMS = List.of(QualityFlag.OK);

    private final TransactionTemplate transactions;
    private final ValidatedReconciliationRepository readings;
    private final TelemetryValidatedPublisher validatedPublisher;
    private final TelemetryReconciliationProperties properties;
    private final TelemetryValidationProperties validationProperties;
    private final MeterRegistry meterRegistry;
    private final MetricCatalog metricCatalog;
    private final Clock clock;

    @Scheduled(fixedDelayString = "#{@telemetryReconciliationProperties.interval.toMillis()}")
    public void reconcile() {
        if (!properties.isEnabled()) {
            return;
        }
        ReconciliationResult result = reconcileMissingValidatedEvents(clock.instant());
        if (result.enqueued() > 0 || result.skipped() > 0) {
            log.info(
                "telemetryValidatedReconciliation enqueued={} skipped={}",
                result.enqueued(),
                result.skipped()
            );
        }
    }

    /** One batch is one transaction, also when the scheduled method of this object calls it. */
    public ReconciliationResult reconcileMissingValidatedEvents(Instant now) {
        return transactions.execute(status -> reconcileBatch(now));
    }

    private ReconciliationResult reconcileBatch(Instant now) {
        List<CandidateReading> candidates = readings.candidates(
            now.minus(properties.getReadingGracePeriod()),
            metricCatalog.all().stream().map(Map.Entry::getKey).toList(),
            validationProperties.getBackfillSourcePrefixes(),
            properties.getBatchSize()
        );
        List<UUID> identifiers = candidates.stream().map(CandidateReading::readingId).toList();
        Map<UUID, Map<String, Double>> valuesByReading = readings.values(identifiers);
        Map<UUID, List<QualityFlag>> flagsByReading = readings.qualityFlags(identifiers);
        int enqueued = 0;
        int skipped = 0;
        for (CandidateReading candidate : candidates) {
            Map<String, Object> metrics = supported(
                valuesByReading.getOrDefault(candidate.readingId(), Map.of())
            );
            if (metrics.isEmpty()) {
                skipped++;
                continue;
            }
            validatedPublisher.publish(
                new TelemetryValidatedEvent(
                    UUID.randomUUID(),
                    candidate.deviceId(),
                    candidate.sourceId(),
                    candidate.recordedAt(),
                    metrics,
                    flagsByReading
                        .getOrDefault(candidate.readingId(), NO_QUALITY_PROBLEMS)
                        .stream()
                        .map(QualityFlag::name)
                        .toList(),
                    now,
                    "v1",
                    null,
                    "telemetry-service",
                    null,
                    now
                ),
                candidate.readingId()
            );
            enqueued++;
        }
        record("enqueued", enqueued);
        record("skipped", skipped);
        return new ReconciliationResult(enqueued, skipped);
    }

    private Map<String, Object> supported(Map<String, Double> values) {
        Map<String, Object> metrics = new LinkedHashMap<>();
        values.forEach((name, value) -> {
            if (metricCatalog.isSupported(name)) {
                metrics.put(name, value);
            }
        });
        return metrics;
    }

    private void record(String outcome, int count) {
        if (count > 0) {
            meterRegistry
                .counter("telemetry.validated.reconciled", "outcome", outcome)
                .increment(count);
        }
    }

    public record ReconciliationResult(int enqueued, int skipped) {}
}
