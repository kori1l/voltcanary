package com.voltcanary.telemetry.repository;

import com.voltcanary.common.events.telemetry.ObservationClock;
import com.voltcanary.common.events.telemetry.ObservationProvenance;
import com.voltcanary.telemetry.domain.MetricSeries;
import com.voltcanary.telemetry.domain.ObservationFreshness;
import com.voltcanary.telemetry.domain.QualityFlag;
import com.voltcanary.telemetry.domain.SeriesValue;
import com.voltcanary.telemetry.domain.SourceReading;
import com.voltcanary.telemetry.domain.TelemetryMeasurement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.ObjDoubleConsumer;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.jdbc.DatabaseDriver;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@RequiredArgsConstructor
public class TelemetryMeasurementRepository {

    private static final int MAX_BATCH_ROWS = 512;
    private static final int BINDINGS_PER_MEASUREMENT = 14;
    private static final int LATEST_RESULT_ROWS = 1;
    private static final int SERIES_PAGE_ROWS = 1000;
    private static final int SERIES_FETCH_ROWS = 5_000;

    private final JdbcTemplate jdbcTemplate;

    public String findUnit(UUID deviceId, String metric) {
        return jdbcTemplate
            .query(
                "select unit from telemetry.measurements where device_id=? and metric_name=? order by recorded_at desc limit ?",
                (row, index) -> row.getString("unit"),
                deviceId,
                metric,
                LATEST_RESULT_ROWS
            )
            .stream()
            .findFirst()
            .orElse("");
    }

    /** Unit of the newest stored value of every given series. */
    public Map<MetricSeries, String> findUnits(List<MetricSeries> series) {
        Map<MetricSeries, String> units = new HashMap<>();
        for (int start = 0; start < series.size(); start += MAX_BATCH_ROWS) {
            var chunk = series.subList(start, Math.min(series.size(), start + MAX_BATCH_ROWS));
            List<Object> arguments = new ArrayList<>();
            arguments.add(LATEST_RESULT_ROWS);
            arguments.addAll(seriesArguments(chunk));
            jdbcTemplate.query(
                """
                select requested.device_id, requested.metric_name, (
                  select m.unit from telemetry.measurements m
                  where m.device_id=requested.device_id and m.metric_name=requested.metric_name
                  order by m.recorded_at desc limit ?
                ) unit
                from (values %s) requested(device_id, metric_name)
                """.formatted(seriesTuples(chunk)),
                row -> {
                    units.put(series(row), row.getString("unit"));
                },
                arguments.toArray()
            );
        }
        return units;
    }

    /**
     * The first {@value #SERIES_PAGE_ROWS} values of every series in time order. The time of the
     * last value that fits is found first, so a dense series is not read to its end.
     */
    public Map<MetricSeries, List<SeriesValue>> findSeries(
        List<MetricSeries> series,
        Instant from,
        Instant to
    ) {
        Map<MetricSeries, List<SeriesValue>> found = new HashMap<>();
        if (series.isEmpty()) {
            return found;
        }
        Timestamp start = Timestamp.from(from);
        Timestamp end = Timestamp.from(to);
        List<Object> arguments = new ArrayList<>(
            List.of(start, end, LATEST_RESULT_ROWS, SERIES_PAGE_ROWS - 1)
        );
        arguments.addAll(seriesArguments(series));
        arguments.addAll(List.of(start, end, end));
        jdbcTemplate.query(
            """
            select bounds.device_id, bounds.metric_name, m.recorded_at, m.metric_value
            from (
              select requested.device_id, requested.metric_name, (
                select b.recorded_at from telemetry.measurements b
                where b.device_id=requested.device_id and b.metric_name=requested.metric_name
                  and b.recorded_at>=? and b.recorded_at<=?
                order by b.recorded_at limit ? offset ?
              ) last_at
              from (values %s) requested(device_id, metric_name)
            ) bounds
            join telemetry.measurements m
              on m.device_id=bounds.device_id and m.metric_name=bounds.metric_name
            where m.recorded_at>=? and m.recorded_at<=?
              and m.recorded_at<=coalesce(bounds.last_at, ?)
            order by m.recorded_at
            """.formatted(seriesTuples(series)),
            row -> {
                var values = found.computeIfAbsent(series(row), ignored -> new ArrayList<>());
                // Several sources can share the time of the last value that fits.
                if (values.size() < SERIES_PAGE_ROWS) {
                    values.add(
                        new SeriesValue(
                            toInstant(row, "recorded_at"),
                            row.getDouble("metric_value")
                        )
                    );
                }
            },
            arguments.toArray()
        );
        return found;
    }

    private static String seriesTuples(List<MetricSeries> series) {
        return String.join(
            ",",
            Collections.nCopies(series.size(), "(cast(? as uuid),cast(? as varchar))")
        );
    }

    private static List<Object> seriesArguments(List<MetricSeries> series) {
        List<Object> arguments = new ArrayList<>();
        for (MetricSeries item : series) {
            arguments.add(item.deviceId());
            arguments.add(item.metric());
        }
        return arguments;
    }

    private static MetricSeries series(ResultSet row) throws SQLException {
        return new MetricSeries(
            row.getObject("device_id", UUID.class),
            row.getString("metric_name")
        );
    }

    public int deleteBefore(UUID accountId, UUID deviceId, Instant before) {
        return jdbcTemplate.update(
            "delete from telemetry.measurements where account_id=? and device_id=? and recorded_at<?",
            accountId,
            deviceId,
            Timestamp.from(before)
        );
    }

    @Transactional
    public int insertAll(UUID accountId, Collection<TelemetryMeasurement> measurements) {
        return insertAll(accountId, measurements, null);
    }

    @Transactional
    public int insertAll(
        UUID accountId,
        Collection<TelemetryMeasurement> measurements,
        ObservationProvenance observation
    ) {
        List<TelemetryMeasurement> batch = List.copyOf(measurements);
        if (batch.isEmpty()) {
            return 0;
        }
        return jdbcTemplate.execute(
            (ConnectionCallback<Integer>) connection -> {
                boolean postgres =
                    DatabaseDriver.fromProductName(
                        connection.getMetaData().getDatabaseProductName()
                    ) == DatabaseDriver.POSTGRESQL;
                int total = 0;
                for (int start = 0; start < batch.size(); start += MAX_BATCH_ROWS) {
                    List<TelemetryMeasurement> chunk = batch.subList(
                        start,
                        Math.min(batch.size(), start + MAX_BATCH_ROWS)
                    );
                    if (postgres) {
                        String tuples = String.join(
                            ",",
                            Collections.nCopies(chunk.size(), "(?,?,?,?,?,?,?,?,?,?,?,?,?,?)")
                        );
                        String sql =
                            "with inserted as (insert into telemetry.measurements " +
                            "(device_id,source_id,recorded_at,metric_name,metric_value,unit,quality,received_at,created_at,account_id,data_source_id,source_revision,observation_clock,live_sample) values " +
                            tuples +
                            " on conflict do nothing returning 1) select count(*) from inserted";
                        try (var statement = connection.prepareStatement(sql)) {
                            for (int index = 0; index < chunk.size(); index++) {
                                bind(
                                    statement,
                                    index * BINDINGS_PER_MEASUREMENT,
                                    chunk.get(index),
                                    accountId,
                                    observation
                                );
                            }
                            try (var result = statement.executeQuery()) {
                                result.next();
                                total += result.getInt(1);
                            }
                        }
                    } else {
                        String sql =
                            "merge into telemetry.measurements target using (values (?,?,?,?,?,?,?,?,?,?,?,?,?,?)) " +
                            "incoming(device_id,source_id,recorded_at,metric_name,metric_value,unit,quality,received_at,created_at,account_id,data_source_id,source_revision,observation_clock,live_sample) " +
                            "on target.device_id=incoming.device_id and target.source_id=incoming.source_id " +
                            "and target.recorded_at=incoming.recorded_at and target.metric_name=incoming.metric_name " +
                            "when not matched then insert (device_id,source_id,recorded_at,metric_name,metric_value,unit,quality,received_at,created_at,account_id,data_source_id,source_revision,observation_clock,live_sample) " +
                            "values(incoming.device_id,incoming.source_id,incoming.recorded_at,incoming.metric_name,incoming.metric_value,incoming.unit,incoming.quality,incoming.received_at,incoming.created_at,incoming.account_id,incoming.data_source_id,incoming.source_revision,incoming.observation_clock,incoming.live_sample)";
                        try (var statement = connection.prepareStatement(sql)) {
                            for (var measurement : chunk) {
                                bind(statement, 0, measurement, accountId, observation);
                                statement.addBatch();
                            }
                            for (int count : statement.executeBatch()) {
                                if (count < 0) {
                                    throw new SQLException(
                                        "Database did not report an exact telemetry insert count"
                                    );
                                }
                                total += count;
                            }
                        }
                    }
                }
                return total;
            }
        );
    }

    private static void bind(
        PreparedStatement statement,
        int offset,
        TelemetryMeasurement measurement,
        UUID accountId,
        ObservationProvenance observation
    ) throws SQLException {
        statement.setObject(offset + 1, measurement.deviceId());
        statement.setString(offset + 2, measurement.sourceId());
        statement.setTimestamp(offset + 3, Timestamp.from(measurement.recordedAt()));
        statement.setString(offset + 4, measurement.metricName());
        statement.setDouble(offset + 5, measurement.metricValue());
        statement.setString(offset + 6, measurement.unit());
        statement.setString(offset + 7, measurement.quality().name());
        statement.setTimestamp(offset + 8, Timestamp.from(measurement.receivedAt()));
        statement.setTimestamp(offset + 9, Timestamp.from(measurement.createdAt()));
        statement.setObject(offset + 10, accountId);
        statement.setObject(offset + 11, observation == null ? null : observation.dataSourceId());
        statement.setObject(offset + 12, observation == null ? null : observation.configVersion());
        statement.setString(offset + 13, observation == null ? null : observation.clock().name());
        statement.setBoolean(
            offset + BINDINGS_PER_MEASUREMENT,
            observation != null && !observation.historicalImport()
        );
    }

    public ObservationFreshness freshness(
        UUID accountId,
        UUID deviceId,
        UUID dataSourceId,
        long revision,
        String metric,
        Instant now
    ) {
        return jdbcTemplate.queryForObject(
            """
            select max(received_at) as receipt_time,
                   max(case when observation_clock=? then recorded_at end) as device_time,
                   max(case when observation_clock=? then recorded_at end) as server_time,
                   max(case when observation_clock=? then recorded_at end) as poll_time
            from telemetry.measurements
            where account_id=? and device_id=? and data_source_id=? and source_revision=? and metric_name=?
              and quality=? and live_sample=true and recorded_at<=? and received_at<=?
            """,
            (rs, index) ->
                new ObservationFreshness(
                    now,
                    toInstant(rs, "receipt_time"),
                    toInstant(rs, "device_time"),
                    toInstant(rs, "server_time"),
                    toInstant(rs, "poll_time")
                ),
            ObservationClock.SOURCE.name(),
            ObservationClock.SERVER.name(),
            ObservationClock.POLL.name(),
            accountId,
            deviceId,
            dataSourceId,
            revision,
            metric,
            QualityFlag.OK.name(),
            Timestamp.from(now),
            Timestamp.from(now)
        );
    }

    public Optional<Instant> latestTimestamp(UUID deviceId) {
        List<Instant> timestamps = jdbcTemplate.query(
            "select recorded_at from telemetry.measurements where device_id = ? order by recorded_at desc limit ?",
            (rs, rowNum) -> toInstant(rs, "recorded_at"),
            deviceId,
            LATEST_RESULT_ROWS
        );
        return timestamps
            .stream()
            .filter(timestamp -> timestamp != null)
            .findFirst();
    }

    public List<TelemetryMeasurement> findByDeviceIdAndTimestamp(UUID deviceId, Instant timestamp) {
        return jdbcTemplate.query(
            """
            select device_id, source_id, recorded_at, metric_name, metric_value, unit, quality, received_at, created_at
            from telemetry.measurements
            where device_id = ? and recorded_at = ?
            order by metric_name
            """,
            this::mapRow,
            deviceId,
            Timestamp.from(timestamp)
        );
    }

    public List<TelemetryMeasurement> findByDeviceIdTimestampAndMetric(
        UUID deviceId,
        Instant timestamp,
        String metric
    ) {
        return jdbcTemplate.query(
            """
            select device_id, source_id, recorded_at, metric_name, metric_value, unit, quality, received_at, created_at
            from telemetry.measurements
            where device_id = ? and recorded_at = ? and metric_name = ?
            """,
            this::mapRow,
            deviceId,
            Timestamp.from(timestamp),
            metric
        );
    }

    public Optional<Instant> latestTimestamp(UUID deviceId, String metric) {
        return jdbcTemplate
            .query(
                "select recorded_at from telemetry.measurements where device_id = ? and metric_name = ? order by recorded_at desc limit ?",
                (rs, rowNum) -> toInstant(rs, "recorded_at"),
                deviceId,
                metric,
                LATEST_RESULT_ROWS
            )
            .stream()
            .findFirst();
    }

    public List<TelemetryMeasurement> findSeries(
        UUID deviceId,
        String metricName,
        Instant from,
        Instant to
    ) {
        return jdbcTemplate.query(
            """
            select device_id, source_id, recorded_at, metric_name, metric_value, unit, quality, received_at, created_at
            from telemetry.measurements
            where device_id = ?
              and metric_name = ?
              and recorded_at >= ?
              and recorded_at <= ?
            order by recorded_at asc
            limit ?
            """,
            this::mapRow,
            deviceId,
            metricName,
            Timestamp.from(from),
            Timestamp.from(to),
            SERIES_PAGE_ROWS
        );
    }

    /**
     * Passes every stored value in time order without holding the range in memory. PostgreSQL uses
     * a cursor for the fetch size only inside a transaction.
     */
    @Transactional(readOnly = true)
    public void forEachValue(
        UUID deviceId,
        String metricName,
        Instant from,
        Instant to,
        ObjDoubleConsumer<Instant> consumer
    ) {
        jdbcTemplate.query(
            connection -> {
                PreparedStatement statement = connection.prepareStatement(
                    """
                    select recorded_at, metric_value
                    from telemetry.measurements
                    where device_id = ?
                      and metric_name = ?
                      and recorded_at >= ?
                      and recorded_at <= ?
                    order by recorded_at asc
                    """
                );
                statement.setFetchSize(SERIES_FETCH_ROWS);
                int parameter = 1;
                statement.setObject(parameter++, deviceId);
                statement.setString(parameter++, metricName);
                statement.setTimestamp(parameter++, Timestamp.from(from));
                statement.setTimestamp(parameter, Timestamp.from(to));
                return statement;
            },
            (RowCallbackHandler) row ->
                consumer.accept(toInstant(row, "recorded_at"), row.getDouble("metric_value"))
        );
    }

    public List<TelemetryMeasurement> findSeriesPage(
        UUID deviceId,
        String metricName,
        Instant from,
        Instant to,
        Instant cursor,
        String cursorSourceId,
        int limit
    ) {
        Instant effectiveCursor = cursor == null ? from.minusNanos(1) : cursor;
        return jdbcTemplate.query(
            """
            select device_id, source_id, recorded_at, metric_name, metric_value, unit, quality, received_at, created_at
            from telemetry.measurements
            where device_id = ?
              and metric_name = ?
              and recorded_at >= ?
              and recorded_at <= ?
              and (recorded_at > ? or (recorded_at = ? and source_id > ?))
            order by recorded_at asc, source_id asc
            limit ?
            """,
            this::mapRow,
            deviceId,
            metricName,
            Timestamp.from(from),
            Timestamp.from(to),
            Timestamp.from(effectiveCursor),
            Timestamp.from(effectiveCursor),
            cursorSourceId,
            limit
        );
    }

    /** Account of the newest stored reading. It leads the source index used by the reads below. */
    public Optional<UUID> latestAccount(UUID deviceId, Instant now) {
        return jdbcTemplate
            .query(
                """
                select account_id
                from telemetry.measurements
                where device_id=? and recorded_at<=?
                order by recorded_at desc
                limit ?
                """,
                (row, index) -> Optional.ofNullable(row.getObject("account_id", UUID.class)),
                deviceId,
                Timestamp.from(now),
                LATEST_RESULT_ROWS
            )
            .stream()
            .findFirst()
            .flatMap(account -> account);
    }

    /** The next stored metric name of one source revision, without reading the device history. */
    public Optional<String> nextSourceMetric(
        UUID accountId,
        UUID deviceId,
        UUID dataSourceId,
        long revision,
        String after
    ) {
        return jdbcTemplate
            .queryForList(
                """
                select metric_name
                from telemetry.measurements
                where account_id=? and device_id=? and data_source_id=? and source_revision=?
                  and metric_name>?
                order by metric_name
                limit ?
                """,
                String.class,
                accountId,
                deviceId,
                dataSourceId,
                revision,
                after,
                LATEST_RESULT_ROWS
            )
            .stream()
            .findFirst();
    }

    /** The latest accepted live value of one metric from exactly this source revision. */
    public Optional<SourceReading> latestLive(
        UUID accountId,
        UUID deviceId,
        UUID dataSourceId,
        long revision,
        String metric,
        Instant now
    ) {
        return jdbcTemplate
            .query(
                """
                select metric_name, metric_value, unit, recorded_at, received_at, observation_clock
                from telemetry.measurements
                where account_id=? and device_id=? and data_source_id=? and source_revision=?
                  and metric_name=? and quality=? and live_sample=true and recorded_at<=?
                order by recorded_at desc
                limit ?
                """,
                (row, index) ->
                    new SourceReading(
                        row.getString("metric_name"),
                        row.getDouble("metric_value"),
                        row.getString("unit"),
                        toInstant(row, "recorded_at"),
                        toInstant(row, "received_at"),
                        ObservationClock.valueOf(row.getString("observation_clock"))
                    ),
                accountId,
                deviceId,
                dataSourceId,
                revision,
                metric,
                QualityFlag.OK.name(),
                Timestamp.from(now),
                LATEST_RESULT_ROWS
            )
            .stream()
            .findFirst();
    }

    /** Ordered raw values in the half-open interval [from, to). */
    public List<TelemetryMeasurement> findInterval(
        UUID deviceId,
        String metric,
        Instant from,
        Instant to,
        int limit
    ) {
        return jdbcTemplate.query(
            """
            select device_id, source_id, recorded_at, metric_name, metric_value, unit, quality, received_at, created_at
            from telemetry.measurements
            where device_id=? and metric_name=? and recorded_at>=? and recorded_at<?
            order by recorded_at, source_id
            limit ?
            """,
            this::mapRow,
            deviceId,
            metric,
            Timestamp.from(from),
            Timestamp.from(to),
            limit
        );
    }

    /** @param from null, together with {@code to}, searches the whole stored history */
    public Map<UUID, List<String>> findMetricNames(List<UUID> devices, Instant from, Instant to) {
        Map<UUID, List<String>> names = new HashMap<>();
        if (devices.isEmpty()) {
            return names;
        }
        List<Object> arguments = new ArrayList<>(devices);
        if (from != null) {
            arguments.add(Timestamp.from(from));
            arguments.add(Timestamp.from(to));
        }
        jdbcTemplate.query(
            """
            select distinct device_id, metric_name
            from telemetry.measurements
            where device_id in (%s)%s
            order by device_id, metric_name
            """.formatted(
                String.join(",", Collections.nCopies(devices.size(), "?")),
                from == null ? "" : " and recorded_at>=? and recorded_at<=?"
            ),
            row -> {
                names
                    .computeIfAbsent(row.getObject("device_id", UUID.class), ignored ->
                        new ArrayList<>()
                    )
                    .add(row.getString("metric_name"));
            },
            arguments.toArray()
        );
        return names;
    }

    public long countByDeviceSourceTimestamp(UUID deviceId, String sourceId, Instant timestamp) {
        Long count = jdbcTemplate.queryForObject(
            """
            select count(*)
            from telemetry.measurements
            where device_id = ? and source_id = ? and recorded_at = ?
            """,
            Long.class,
            deviceId,
            sourceId,
            Timestamp.from(timestamp)
        );
        return count == null ? 0 : count;
    }

    private TelemetryMeasurement mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new TelemetryMeasurement(
            rs.getObject("device_id", UUID.class),
            rs.getString("source_id"),
            toInstant(rs, "recorded_at"),
            rs.getString("metric_name"),
            rs.getDouble("metric_value"),
            rs.getString("unit"),
            QualityFlag.valueOf(rs.getString("quality")),
            toInstant(rs, "received_at"),
            toInstant(rs, "created_at")
        );
    }

    private Instant toInstant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }
}
