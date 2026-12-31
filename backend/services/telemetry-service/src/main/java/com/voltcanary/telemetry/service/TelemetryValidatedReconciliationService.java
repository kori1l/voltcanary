package com.voltcanary.telemetry.service;

import com.voltcanary.common.events.telemetry.TelemetryValidatedEvent;
import com.voltcanary.telemetry.config.TelemetryReconciliationProperties;
import com.voltcanary.telemetry.config.TelemetryValidationProperties;
import com.voltcanary.telemetry.producer.TelemetryValidatedPublisher;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
@Slf4j
public class TelemetryValidatedReconciliationService {

    private static final List<String> NO_QUALITY_PROBLEMS = List.of("OK");

    private final TransactionTemplate transactions;
    private final JdbcTemplate jdbcTemplate;
    private final TelemetryValidatedPublisher validatedPublisher;
    private final TelemetryReconciliationProperties properties;
    private final TelemetryValidationProperties validationProperties;
    private final MeterRegistry meterRegistry;
    private final MetricCatalog metricCatalog;

    @Scheduled(fixedDelayString = "#{@telemetryReconciliationProperties.interval.toMillis()}")
    public void reconcile() {
        if (!properties.isEnabled()) {
            return;
        }
        ReconciliationResult result = reconcileMissingValidatedEvents(Instant.now());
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
        List<CandidateReading> candidates = findCandidates(
            now.minus(properties.getReadingGracePeriod())
        );
        Map<UUID, Map<String, Object>> metricsByReading = metricsFor(candidates);
        Map<UUID, List<String>> flagsByReading = qualityFlagsFor(candidates);
        int enqueued = 0;
        int skipped = 0;
        for (CandidateReading candidate : candidates) {
            Map<String, Object> metrics = metricsByReading.getOrDefault(
                candidate.readingId(),
                Map.of()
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
                    flagsByReading.getOrDefault(candidate.readingId(), NO_QUALITY_PROBLEMS),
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

    private List<CandidateReading> findCandidates(Instant receivedBefore) {
        QueryParts query = candidateQuery();
        return jdbcTemplate.query(
            query.sql(),
            ps -> {
                ps.setTimestamp(1, Timestamp.from(receivedBefore));
                int index = 2;
                for (String prefix : validationProperties.getBackfillSourcePrefixes()) {
                    ps.setString(index++, prefix + "%");
                }
                ps.setInt(index, properties.getBatchSize());
            },
            (rs, rowNum) -> candidate(rs)
        );
    }

    private QueryParts candidateQuery() {
        StringBuilder sql = new StringBuilder(
            """
            select r.id, r.device_id, r.source_id, r.recorded_at
            from telemetry_readings r
            where r.received_at <= ?
              and not exists (
                select 1 from variable_measurement_lineage l
                where l.device_id=r.device_id and l.external_source_id=r.source_id
                  and l.recorded_at=r.recorded_at
              )
              and not exists (
                select 1
                from telemetry_event_outbox o
                where o.reading_id = r.id
                  and o.topic = 'telemetry.validated.v1'
              )
              and exists (
                select 1
                from telemetry.measurements m
                where m.device_id = r.device_id
                  and m.source_id = r.source_id
                  and m.recorded_at = r.recorded_at
                  and m.metric_name in (%s)
              )
            """.formatted(
                metricCatalog
                    .all()
                    .stream()
                    .map(entry -> "'" + entry.getKey() + "'")
                    .collect(java.util.stream.Collectors.joining(","))
            )
        );
        for (int i = 0; i < validationProperties.getBackfillSourcePrefixes().size(); i++) {
            sql.append("  and (r.source_id is null or r.source_id not like ?)\n");
        }
        sql.append("order by r.received_at asc limit ?");
        return new QueryParts(sql.toString());
    }

    private CandidateReading candidate(ResultSet rs) throws java.sql.SQLException {
        return new CandidateReading(
            rs.getObject("id", UUID.class),
            rs.getObject("device_id", UUID.class),
            rs.getString("source_id"),
            rs.getTimestamp("recorded_at").toInstant()
        );
    }

    private Map<UUID, Map<String, Object>> metricsFor(List<CandidateReading> candidates) {
        Map<UUID, Map<String, Object>> metrics = new HashMap<>();
        if (candidates.isEmpty()) {
            return metrics;
        }
        jdbcTemplate.query(
            """
            select r.id, m.metric_name, m.metric_value
            from telemetry_readings r
            join telemetry.measurements m on m.device_id = r.device_id
              and m.source_id = r.source_id
              and m.recorded_at = r.recorded_at
            where r.id in (%s)
            order by r.id, m.metric_name
            """.formatted(placeholders(candidates)),
            (RowCallbackHandler) row -> {
                String name = row.getString("metric_name");
                if (metricCatalog.isSupported(name)) {
                    metrics
                        .computeIfAbsent(row.getObject("id", UUID.class), ignored ->
                            new LinkedHashMap<>()
                        )
                        .put(name, row.getDouble("metric_value"));
                }
            },
            identifiers(candidates)
        );
        return metrics;
    }

    private Map<UUID, List<String>> qualityFlagsFor(List<CandidateReading> candidates) {
        Map<UUID, List<String>> flags = new HashMap<>();
        if (candidates.isEmpty()) {
            return flags;
        }
        jdbcTemplate.query(
            """
            select reading_id, flag
            from telemetry_quality_flags
            where reading_id in (%s)
            order by reading_id, flag
            """.formatted(placeholders(candidates)),
            (RowCallbackHandler) row ->
                flags
                    .computeIfAbsent(row.getObject("reading_id", UUID.class), ignored ->
                        new ArrayList<>()
                    )
                    .add(row.getString("flag")),
            identifiers(candidates)
        );
        return flags;
    }

    private static String placeholders(List<CandidateReading> candidates) {
        return String.join(",", Collections.nCopies(candidates.size(), "?"));
    }

    private static Object[] identifiers(List<CandidateReading> candidates) {
        return candidates.stream().map(CandidateReading::readingId).toArray();
    }

    private void record(String outcome, int count) {
        if (count > 0) {
            meterRegistry
                .counter("telemetry.validated.reconciled", "outcome", outcome)
                .increment(count);
        }
    }

    private record QueryParts(String sql) {}

    private record CandidateReading(
        UUID readingId,
        UUID deviceId,
        String sourceId,
        Instant recordedAt
    ) {}

    public record ReconciliationResult(int enqueued, int skipped) {}
}
