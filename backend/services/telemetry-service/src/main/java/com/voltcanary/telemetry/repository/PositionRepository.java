package com.voltcanary.telemetry.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.events.telemetry.TelemetryReceivedEvent;
import com.voltcanary.common.events.telemetry.TransportContext;
import com.voltcanary.telemetry.domain.PositionPoint;
import com.voltcanary.telemetry.domain.PositionReadPolicy;
import com.voltcanary.telemetry.domain.PositionTarget;
import com.voltcanary.telemetry.domain.QualityFlag;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.boot.jdbc.DatabaseDriver;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PositionRepository {

    private final JdbcTemplate jdbc;
    private final boolean postgres;
    private final ObjectMapper mapper;
    private final Clock clock;

    public PositionRepository(JdbcTemplate jdbc, ObjectMapper mapper, Clock clock) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.clock = clock;
        postgres = Boolean.TRUE.equals(
            jdbc.execute(
                (ConnectionCallback<Boolean>) connection ->
                    DatabaseDriver.fromProductName(
                        connection.getMetaData().getDatabaseProductName()
                    ) == DatabaseDriver.POSTGRESQL
            )
        );
    }

    public void insert(TelemetryReceivedEvent event, UUID readingId, Set<QualityFlag> quality) {
        String sql = """
        insert into telemetry.positions
        (reading_id,event_id,device_id,source_id,recorded_at,received_at,latitude,longitude,speed_kmh,heading_deg,quality,ignition,fuel_percent,odometer_km,transport_context,configured_fields)
        values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
        """;
        if (postgres) {
            sql += " on conflict (device_id,source_id,recorded_at) do nothing";
        } else if (
            jdbc.queryForObject(
                "select count(*) from telemetry.positions where device_id=? and source_id=? and recorded_at=?",
                Long.class,
                event.deviceId(),
                event.sourceId(),
                Timestamp.from(event.timestamp())
            ) > 0
        ) {
            return;
        }
        jdbc.update(
            sql,
            readingId,
            event.eventId(),
            event.deviceId(),
            event.sourceId(),
            Timestamp.from(event.timestamp()),
            Timestamp.from(event.receivedAt() == null ? clock.instant() : event.receivedAt()),
            value(event, "latitude"),
            value(event, "longitude"),
            value(event, "speedKmh"),
            value(event, "headingDeg"),
            quality.isEmpty()
                ? QualityFlag.OK.name()
                : quality.stream().map(QualityFlag::name).collect(Collectors.joining(",")),
            value(event, "ignition"),
            value(event, "fuelPercent"),
            value(event, "odometerKm"),
            encodeContext(event.metrics()),
            encodeFields(event.metrics())
        );
    }

    /**
     * Newest position of every stream at or before the given time, in one statement. A stream
     * without a position is absent. The inner limit keeps one index lookup per stream.
     */
    public Map<PositionTarget, PositionPoint> latest(
        Collection<PositionTarget> targets,
        Instant asOf
    ) {
        Map<PositionTarget, PositionPoint> points = new HashMap<>();
        List<PositionTarget> streams = targets.stream().distinct().toList();
        if (streams.isEmpty()) return points;
        List<Object> arguments = new ArrayList<>();
        arguments.add(Timestamp.from(asOf));
        arguments.add(PositionReadPolicy.LATEST_ROWS);
        bind(arguments, streams);
        arguments.add(streams.size());
        jdbc.query(
            """
            select p.*
            from (
              select stream.device_id, stream.source_id, (
                select candidate.recorded_at from telemetry.positions candidate
                where candidate.device_id=stream.device_id and candidate.source_id=stream.source_id
                  and candidate.recorded_at<=?
                order by candidate.recorded_at desc limit ?
              ) recorded_at
              from (values %s) stream(device_id,source_id)
              limit ?
            ) newest
            join telemetry.positions p on p.device_id=newest.device_id
              and p.source_id=newest.source_id and p.recorded_at=newest.recorded_at
            """.formatted(placeholders(streams, "(cast(? as uuid),cast(? as varchar))")),
            row -> {
                points.put(target(row), point(row));
            },
            arguments.toArray()
        );
        return points;
    }

    /** Newest positions first, at most the probe limit for every stream, in one statement. */
    public Map<PositionTarget, List<PositionPoint>> history(
        Collection<PositionTarget> targets,
        Instant from,
        Instant to
    ) {
        Map<PositionTarget, List<PositionPoint>> points = new HashMap<>();
        List<PositionTarget> streams = targets.stream().distinct().toList();
        if (streams.isEmpty()) return points;
        List<Object> arguments = new ArrayList<>();
        bind(arguments, streams);
        arguments.add(Timestamp.from(from));
        arguments.add(Timestamp.from(to));
        arguments.add(PositionReadPolicy.HISTORY_PROBE_POINTS);
        jdbc.query(
            """
            select * from (
              select p.*, row_number() over(
                partition by device_id,source_id order by recorded_at desc
              ) newest_rank
              from telemetry.positions p
              where (device_id,source_id) in (%s) and recorded_at>? and recorded_at<=?
            ) ranked
            where newest_rank<=?
            order by device_id,source_id,recorded_at desc
            """.formatted(placeholders(streams, "(?,?)")),
            row -> {
                points.computeIfAbsent(target(row), ignored -> new ArrayList<>()).add(point(row));
            },
            arguments.toArray()
        );
        return points;
    }

    private static String placeholders(List<PositionTarget> streams, String row) {
        return String.join(",", Collections.nCopies(streams.size(), row));
    }

    private static void bind(List<Object> arguments, List<PositionTarget> streams) {
        for (PositionTarget stream : streams) {
            arguments.add(stream.deviceId());
            arguments.add(stream.sourceId());
        }
    }

    private static PositionTarget target(ResultSet row) throws SQLException {
        return new PositionTarget(
            row.getObject("device_id", UUID.class),
            row.getString("source_id")
        );
    }

    public int deleteBefore(UUID device, Instant before) {
        return jdbc.update(
            "delete from telemetry.positions where device_id=? and recorded_at<?",
            device,
            Timestamp.from(before)
        );
    }

    public List<PositionPoint> recordings(
        UUID device,
        String source,
        Instant after,
        Instant to,
        int limit
    ) {
        return jdbc.query(
            "select * from telemetry.positions where device_id=? and source_id=? and recorded_at>? and recorded_at<=? order by recorded_at asc limit ?",
            (row, index) -> point(row),
            device,
            source,
            Timestamp.from(after),
            Timestamp.from(to),
            limit
        );
    }

    private PositionPoint point(ResultSet row) throws SQLException {
        return new PositionPoint(
            row.getTimestamp("recorded_at").toInstant(),
            row.getTimestamp("received_at").toInstant(),
            row.getDouble("latitude"),
            row.getDouble("longitude"),
            (Double) row.getObject("speed_kmh"),
            (Double) row.getObject("heading_deg"),
            Arrays.asList(row.getString("quality").split(",")),
            (Double) row.getObject("ignition"),
            (Double) row.getObject("fuel_percent"),
            (Double) row.getObject("odometer_km"),
            decodeContext(row.getString("transport_context")),
            decodeFields(row.getString("configured_fields"))
        );
    }

    private String encodeFields(java.util.Map<String, Object> metrics) {
        try {
            return mapper.writeValueAsString(
                com.voltcanary.common.events.telemetry.ConfiguredFields.values(metrics)
            );
        } catch (JsonProcessingException failure) {
            throw new IllegalArgumentException("Invalid configured fields", failure);
        }
    }

    private java.util.Map<String, java.util.Map<String, Object>> decodeFields(
        String json
    ) throws SQLException {
        if (json == null) return java.util.Map.of();
        try {
            return mapper.readValue(
                json,
                new com.fasterxml.jackson.core.type.TypeReference<
                    java.util.Map<String, java.util.Map<String, Object>>
                >() {}
            );
        } catch (JsonProcessingException failure) {
            throw new SQLException("Invalid stored fields", failure);
        }
    }

    private String encodeContext(java.util.Map<String, Object> metrics) {
        var context = TransportContext.fromMetrics(metrics);
        if (context == null) return null;
        try {
            return mapper.writeValueAsString(context);
        } catch (JsonProcessingException invalid) {
            throw new IllegalArgumentException("Invalid transport context", invalid);
        }
    }

    private TransportContext decodeContext(String json) throws SQLException {
        if (json == null) return null;
        try {
            return mapper.readValue(json, TransportContext.class);
        } catch (JsonProcessingException invalid) {
            throw new SQLException("Invalid stored transport context", invalid);
        }
    }

    private Double value(TelemetryReceivedEvent event, String metric) {
        return event.metrics().get(metric) instanceof Number number ? number.doubleValue() : null;
    }
}
