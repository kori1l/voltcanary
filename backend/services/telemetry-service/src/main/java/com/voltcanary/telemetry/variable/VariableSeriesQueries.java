package com.voltcanary.telemetry.variable;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.events.telemetry.VariableOrigin;
import com.voltcanary.common.events.telemetry.VariableUnit;
import com.voltcanary.telemetry.domain.TelemetryFailure;
import com.voltcanary.telemetry.variable.domain.VariableAggregationMode;
import com.voltcanary.telemetry.variable.domain.VariableEvaluationStatus;
import com.voltcanary.telemetry.variable.domain.VariableSeriesPolicy;
import com.voltcanary.telemetry.variable.domain.VariableSeriesReducer;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class VariableSeriesQueries {

    public record Descriptor(
        UUID variableId,
        UUID dataSourceId,
        String sourceId,
        String key,
        String label,
        VariableOrigin origin,
        VariableUnit unit,
        int revision,
        long generation,
        boolean enabled,
        String metricToken
    ) {
        public Descriptor withEnabled(boolean value) {
            return new Descriptor(
                variableId,
                dataSourceId,
                sourceId,
                key,
                label,
                origin,
                unit,
                revision,
                generation,
                value,
                metricToken
            );
        }
    }

    public record Point(
        Instant timestamp,
        double value,
        int revision,
        long generation,
        long count,
        double minimum,
        double maximum
    ) {}

    public record Series(
        UUID deviceId,
        UUID variableId,
        UUID dataSourceId,
        String metric,
        VariableUnit unit,
        List<Point> points,
        boolean hasMore,
        Instant nextCursor,
        VariableAggregationMode aggregationMode
    ) {}

    public record LineageOutcome(
        UUID variableId,
        int revision,
        long generation,
        VariableEvaluationStatus status,
        Instant recordedAt
    ) {}

    private final JdbcTemplate jdbc;

    public List<Descriptor> descriptors(UUID device) {
        return jdbc.query(
            "select * from variable_series_catalog where device_id=? order by label,data_source_id,variable_id",
            (row, index) ->
                new Descriptor(
                    row.getObject("variable_id", UUID.class),
                    row.getObject("data_source_id", UUID.class),
                    row.getString("external_source_id"),
                    row.getString("variable_key"),
                    row.getString("label"),
                    VariableOrigin.valueOf(row.getString("origin")),
                    VariableUnit.fromWire(row.getString("unit")),
                    row.getInt("revision"),
                    row.getLong("generation"),
                    row.getBoolean("enabled"),
                    row.getString("metric_token")
                ),
            device
        );
    }

    public Descriptor descriptor(UUID device, UUID source, UUID variable) {
        return descriptors(device)
            .stream()
            .filter(
                item -> item.dataSourceId().equals(source) && item.variableId().equals(variable)
            )
            .findFirst()
            .orElseThrow(() ->
                new ApplicationFailure(
                    TelemetryFailure.VARIABLE_SERIES_MISSING,
                    "Variable series not found"
                )
            );
    }

    public Series read(
        UUID device,
        UUID source,
        UUID variable,
        Instant from,
        Instant to,
        int limit,
        Instant cursor,
        long bucketSeconds,
        VariableSeriesReducer reducer
    ) {
        if (
            from == null ||
            to == null ||
            !from.isBefore(to) ||
            Duration.between(from, to).compareTo(VariableSeriesPolicy.MAX_RANGE) > 0 ||
            limit < VariableSeriesPolicy.MIN_PAGE_ROWS ||
            limit > VariableSeriesPolicy.MAX_PAGE_ROWS ||
            bucketSeconds < VariableSeriesPolicy.RAW_BUCKET_SECONDS ||
            reducer == null ||
            (bucketSeconds > VariableSeriesPolicy.RAW_BUCKET_SECONDS &&
                (bucketSeconds > VariableSeriesPolicy.MAX_RANGE.toSeconds() ||
                    Duration.between(from, to).toSeconds() / bucketSeconds >
                        VariableSeriesPolicy.MAX_AGGREGATION_BUCKETS)) ||
            (cursor != null && (cursor.isBefore(from) || cursor.isAfter(to)))
        ) {
            throw new IllegalArgumentException("Invalid variable range, resolution or cursor");
        }
        var descriptor = descriptor(device, source, variable);
        String join = """
        from variable_measurement_lineage l join telemetry.measurements m
        on m.device_id=l.device_id and m.source_id=l.external_source_id
        and m.recorded_at=l.recorded_at and m.metric_name=l.metric_token
        where l.device_id=? and l.data_source_id=? and l.variable_id=?
        and l.status=? and l.recorded_at>=? and l.recorded_at<?
        """;
        var arguments = new java.util.ArrayList<Object>(
            List.of(
                device,
                source,
                variable,
                VariableEvaluationStatus.OK.name(),
                Timestamp.from(from),
                Timestamp.from(to)
            )
        );
        if (cursor != null) {
            join += " and l.recorded_at>?";
            arguments.add(Timestamp.from(cursor));
        }
        String sql;
        if (bucketSeconds == VariableSeriesPolicy.RAW_BUCKET_SECONDS) {
            sql =
                "select m.recorded_at,m.metric_value,l.revision,l.bundle_generation,? sample_count,m.metric_value minimum,m.metric_value maximum " +
                join +
                " order by m.recorded_at,l.revision limit ?";
            arguments.add(0, VariableSeriesPolicy.RAW_SAMPLE_COUNT);
        } else {
            sql =
                "select min(m.recorded_at) recorded_at," +
                reducer.name() +
                "(m.metric_value) metric_value,l.revision,l.bundle_generation," +
                "count(*) sample_count,min(m.metric_value) minimum,max(m.metric_value) maximum " +
                join +
                " group by floor(extract(epoch from m.recorded_at)/?),l.revision,l.bundle_generation order by min(m.recorded_at),l.revision limit ?";
            arguments.add(bucketSeconds);
        }
        arguments.add(limit + VariableSeriesPolicy.NEXT_PAGE_PROBE_ROWS);
        List<Point> fetched = jdbc.query(
            sql,
            (row, index) ->
                new Point(
                    row.getTimestamp("recorded_at").toInstant(),
                    row.getDouble("metric_value"),
                    row.getInt("revision"),
                    row.getLong("bundle_generation"),
                    row.getLong("sample_count"),
                    row.getDouble("minimum"),
                    row.getDouble("maximum")
                ),
            arguments.toArray()
        );
        boolean more = fetched.size() > limit;
        List<Point> points = more ? fetched.subList(0, limit) : fetched;
        return new Series(
            device,
            variable,
            source,
            descriptor.metricToken(),
            descriptor.unit(),
            points,
            more,
            more ? points.getLast().timestamp() : null,
            bucketSeconds == VariableSeriesPolicy.RAW_BUCKET_SECONDS
                ? VariableAggregationMode.RAW
                : reducer.aggregationMode()
        );
    }

    public Series latest(UUID device, UUID source, UUID variable) {
        var descriptor = descriptor(device, source, variable);
        List<Point> points = jdbc.query(
            """
            select m.recorded_at,m.metric_value,l.revision,l.bundle_generation from variable_measurement_lineage l
            join telemetry.measurements m on m.device_id=l.device_id and m.source_id=l.external_source_id
            and m.recorded_at=l.recorded_at and m.metric_name=l.metric_token
            where l.device_id=? and l.data_source_id=? and l.variable_id=? and l.status=?
            order by l.recorded_at desc,l.revision desc,l.id desc limit ?
            """,
            (row, index) ->
                new Point(
                    row.getTimestamp("recorded_at").toInstant(),
                    row.getDouble("metric_value"),
                    row.getInt("revision"),
                    row.getLong("bundle_generation"),
                    VariableSeriesPolicy.RAW_SAMPLE_COUNT,
                    row.getDouble("metric_value"),
                    row.getDouble("metric_value")
                ),
            device,
            source,
            variable,
            VariableEvaluationStatus.OK.name(),
            VariableSeriesPolicy.LATEST_ROWS
        );
        return new Series(
            device,
            variable,
            source,
            descriptor.metricToken(),
            descriptor.unit(),
            points,
            false,
            null,
            VariableAggregationMode.LATEST
        );
    }

    public List<LineageOutcome> outcomes(UUID device, UUID source) {
        return jdbc.query(
            """
            select variable_id,revision,bundle_generation,status,recorded_at from variable_measurement_lineage
            where device_id=? and data_source_id=? order by recorded_at desc,id desc limit ?
            """,
            (row, index) ->
                new LineageOutcome(
                    row.getObject("variable_id", UUID.class),
                    row.getInt("revision"),
                    row.getLong("bundle_generation"),
                    VariableEvaluationStatus.valueOf(row.getString("status")),
                    row.getTimestamp("recorded_at").toInstant()
                ),
            device,
            source,
            VariableSeriesPolicy.LINEAGE_ROWS
        );
    }
}
