package com.voltcanary.telemetry.variable;

import com.voltcanary.common.events.telemetry.VariableOrigin;
import com.voltcanary.common.events.telemetry.VariableUnit;
import com.voltcanary.common.web.DashboardOwnerReadRequest;
import com.voltcanary.telemetry.variable.domain.VariableEvaluationStatus;
import com.voltcanary.telemetry.variable.domain.VariableSeriesData;
import com.voltcanary.telemetry.variable.domain.VariableSeriesPolicy;
import com.voltcanary.telemetry.variable.domain.VariableSeriesReducer;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Reads the series catalogue and the measurements joined with their lineage. */
@Repository
@RequiredArgsConstructor
public class VariableSeriesRepository {

    /** One series of a device within a half-open time range. */
    public record Range(UUID device, UUID source, UUID variable, Instant from, Instant to) {}

    private final JdbcTemplate jdbc;

    public List<VariableSeriesData.Descriptor> descriptors(UUID device) {
        return jdbc.query(
            "select * from variable_series_catalog where device_id=? order by label,data_source_id,variable_id",
            (row, index) ->
                new VariableSeriesData.Descriptor(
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

    /**
     * @param cursor null starts at the beginning of the range
     * @param bucketSeconds {@link VariableSeriesPolicy#RAW_BUCKET_SECONDS} reads single measurements
     */
    public List<VariableSeriesData.Point> points(
        Range range,
        Instant cursor,
        long bucketSeconds,
        VariableSeriesReducer reducer,
        int rows
    ) {
        String join = """
        from variable_measurement_lineage l join telemetry.measurements m
        on m.device_id=l.device_id and m.source_id=l.external_source_id
        and m.recorded_at=l.recorded_at and m.metric_name=l.metric_token
        where l.device_id=? and l.data_source_id=? and l.variable_id=?
        and l.status=? and l.recorded_at>=? and l.recorded_at<?
        """;
        var arguments = new ArrayList<Object>(
            List.of(
                range.device(),
                range.source(),
                range.variable(),
                VariableEvaluationStatus.OK.name(),
                Timestamp.from(range.from()),
                Timestamp.from(range.to())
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
        arguments.add(rows);
        return jdbc.query(
            sql,
            (row, index) ->
                new VariableSeriesData.Point(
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
    }

    public List<VariableSeriesData.Point> latest(UUID device, UUID source, UUID variable) {
        return jdbc.query(
            """
            select m.recorded_at,m.metric_value,l.revision,l.bundle_generation from variable_measurement_lineage l
            join telemetry.measurements m on m.device_id=l.device_id and m.source_id=l.external_source_id
            and m.recorded_at=l.recorded_at and m.metric_name=l.metric_token
            where l.device_id=? and l.data_source_id=? and l.variable_id=? and l.status=?
            order by l.recorded_at desc,l.revision desc,l.id desc limit ?
            """,
            (row, index) ->
                new VariableSeriesData.Point(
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
    }

    public List<VariableSeriesData.LineageOutcome> outcomes(UUID device, UUID source) {
        return jdbc.query(
            """
            select variable_id,revision,bundle_generation,status,recorded_at from variable_measurement_lineage
            where device_id=? and data_source_id=? order by recorded_at desc,id desc limit ?
            """,
            (row, index) ->
                new VariableSeriesData.LineageOutcome(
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

    /** Display bins of every revision and bundle generation, one more row than a graph may have. */
    public List<Map<String, Object>> displayBins(
        DashboardOwnerReadRequest request,
        DashboardOwnerReadRequest.Series selection,
        long seconds
    ) {
        return jdbc.queryForList(
            """
            WITH raw AS (
              SELECT m.recorded_at,m.metric_value,m.unit,l.revision,l.bundle_generation,
                lag(m.recorded_at) OVER(PARTITION BY l.revision,l.bundle_generation ORDER BY m.recorded_at) previous_at
              FROM telemetry.measurements m JOIN variable_measurement_lineage l
                ON m.device_id=l.device_id AND m.source_id=l.external_source_id
                AND m.recorded_at=l.recorded_at AND m.metric_name=l.metric_token
              WHERE l.device_id=? AND l.data_source_id=? AND l.variable_id=? AND l.account_id=?
                AND l.status=? AND m.recorded_at>=? AND m.recorded_at<?
            ), bins AS (
              SELECT *,least(?,floor(extract(epoch FROM recorded_at-?)/?*?)) bucket
              FROM raw
            )
            SELECT bucket,revision,bundle_generation,unit,count(*) sample_count,min(metric_value) minimum,max(metric_value) maximum,
              avg(metric_value) mean,min(recorded_at) first_at,max(recorded_at) last_at,
              (array_agg(metric_value ORDER BY recorded_at))[1] first_value,
              (array_agg(metric_value ORDER BY recorded_at DESC))[1] last_value,
              (array_agg(recorded_at ORDER BY metric_value,recorded_at))[1] minimum_at,
              (array_agg(recorded_at ORDER BY metric_value DESC,recorded_at))[1] maximum_at,
              count(*) FILTER(WHERE extract(epoch FROM recorded_at-previous_at)>?) gap_count
            FROM bins GROUP BY bucket,revision,bundle_generation,unit ORDER BY bucket,revision,bundle_generation LIMIT ?
            """,
            selection.deviceId(),
            selection.dataSourceId(),
            selection.variableId(),
            request.accountId(),
            VariableEvaluationStatus.OK.name(),
            Timestamp.from(request.time().from()),
            Timestamp.from(request.time().to()),
            VariableSeriesPolicy.LAST_DISPLAY_BUCKET,
            Timestamp.from(request.time().from()),
            seconds,
            VariableSeriesPolicy.DISPLAY_BUCKETS,
            VariableSeriesPolicy.DISPLAY_GAP.toSeconds(),
            VariableSeriesPolicy.DISPLAY_SCAN_ROWS
        );
    }
}
