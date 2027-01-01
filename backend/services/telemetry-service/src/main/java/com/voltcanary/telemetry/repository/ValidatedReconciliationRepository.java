package com.voltcanary.telemetry.repository;

import com.voltcanary.telemetry.domain.QualityFlag;
import com.voltcanary.telemetry.event.TelemetryTopics;
import java.sql.ResultSet;
import java.sql.SQLException;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;

/** Accepted readings for which no validated event has been written. */
@Repository
@RequiredArgsConstructor
public class ValidatedReconciliationRepository {

    public record CandidateReading(
        UUID readingId,
        UUID deviceId,
        String sourceId,
        Instant recordedAt
    ) {}

    private final JdbcTemplate jdbcTemplate;

    /** @param metrics known metric names; a reading without any of them is no candidate */
    public List<CandidateReading> candidates(
        Instant receivedBefore,
        List<String> metrics,
        List<String> excludedSourcePrefixes,
        int limit
    ) {
        List<Object> arguments = new ArrayList<>();
        arguments.add(Timestamp.from(receivedBefore));
        arguments.add(TelemetryTopics.TELEMETRY_VALIDATED_V1);
        arguments.addAll(metrics);
        excludedSourcePrefixes.forEach(prefix -> arguments.add(prefix + "%"));
        arguments.add(limit);
        return jdbcTemplate.query(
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
                  and o.topic = ?
              )
              and exists (
                select 1
                from telemetry.measurements m
                where m.device_id = r.device_id
                  and m.source_id = r.source_id
                  and m.recorded_at = r.recorded_at
                  and m.metric_name in (%s)
              )
            %s
            order by r.received_at asc limit ?
            """.formatted(
                placeholders(metrics.size()),
                "  and (r.source_id is null or r.source_id not like ?)\n".repeat(
                    excludedSourcePrefixes.size()
                )
            ),
            (row, index) -> candidate(row),
            arguments.toArray()
        );
    }

    private static CandidateReading candidate(ResultSet row) throws SQLException {
        return new CandidateReading(
            row.getObject("id", UUID.class),
            row.getObject("device_id", UUID.class),
            row.getString("source_id"),
            row.getTimestamp("recorded_at").toInstant()
        );
    }

    /** Stored values by reading and metric name. */
    public Map<UUID, Map<String, Double>> values(List<UUID> readings) {
        Map<UUID, Map<String, Double>> values = new HashMap<>();
        if (readings.isEmpty()) {
            return values;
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
            """.formatted(placeholders(readings.size())),
            (RowCallbackHandler) row ->
                values
                    .computeIfAbsent(row.getObject("id", UUID.class), ignored ->
                        new LinkedHashMap<>()
                    )
                    .put(row.getString("metric_name"), row.getDouble("metric_value")),
            readings.toArray()
        );
        return values;
    }

    public Map<UUID, List<QualityFlag>> qualityFlags(List<UUID> readings) {
        Map<UUID, List<QualityFlag>> flags = new HashMap<>();
        if (readings.isEmpty()) {
            return flags;
        }
        jdbcTemplate.query(
            """
            select reading_id, flag
            from telemetry_quality_flags
            where reading_id in (%s)
            order by reading_id, flag
            """.formatted(placeholders(readings.size())),
            (RowCallbackHandler) row ->
                flags
                    .computeIfAbsent(row.getObject("reading_id", UUID.class), ignored ->
                        new ArrayList<>()
                    )
                    .add(QualityFlag.valueOf(row.getString("flag"))),
            readings.toArray()
        );
        return flags;
    }

    private static String placeholders(int count) {
        return String.join(",", Collections.nCopies(count, "?"));
    }
}
