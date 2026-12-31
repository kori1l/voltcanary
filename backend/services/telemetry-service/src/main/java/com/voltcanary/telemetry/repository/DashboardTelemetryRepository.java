package com.voltcanary.telemetry.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.common.web.DashboardOwnerReadRequest;
import com.voltcanary.telemetry.domain.DisplayAggregation;
import com.voltcanary.telemetry.domain.MetricCatalog;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Full qualified reducers and bounded display bins, all within the telemetry owner. */
@Repository
@RequiredArgsConstructor
public class DashboardTelemetryRepository {

    private static final int DISPLAY_BUCKETS = 200;
    private static final int MAX_BOOLEAN_STATES = 1000;

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final MetricCatalog catalog;

    /** Joins the caller's transaction; the limit ends with it. */
    public void limitStatementTime() {
        jdbc.execute("SET LOCAL statement_timeout='3s'");
    }

    /** Adds the stored units of metrics that the catalog does not describe. */
    public void discover(
        ArrayNode registered,
        UUID account,
        List<UUID> allowed,
        Set<String> requestedMetrics
    ) {
        List<Object> metricArgs = new ArrayList<>(allowed);
        metricArgs.add(account);
        metricArgs.addAll(requestedMetrics);
        jdbc.query(
            "SELECT DISTINCT metric_name,unit FROM telemetry.measurements WHERE device_id IN (" +
                placeholders(allowed.size()) +
                ") AND (account_id=? OR account_id IS NULL) AND metric_name IN (" +
                placeholders(requestedMetrics.size()) +
                ")",
            row -> {
                if (catalog.find(row.getString("metric_name")).isEmpty()) {
                    registered
                        .addObject()
                        .put("key", row.getString("metric_name"))
                        .put("unit", row.getString("unit"));
                }
            },
            metricArgs.toArray()
        );
    }

    public void latest(ArrayNode target, DashboardOwnerReadRequest request, List<UUID> ids) {
        List<Object> args = new ArrayList<>(ids);
        args.add(request.accountId());
        args.add(Timestamp.from(request.time().asOf()));
        jdbc.query(
            LatestTelemetrySql.forDevices(ids.size()),
            row -> {
                ObjectNode value = target
                    .addObject()
                    .put("deviceId", row.getString("device_id"))
                    .put("metric", row.getString("metric_name"))
                    .put("unit", row.getString("unit"))
                    .put("value", row.getDouble("metric_value"))
                    .put("sourceId", row.getString("source_id"))
                    .put("quality", row.getString("quality"));
                time(value, row, "recorded_at", "measuredAt");
                time(value, row, "received_at", "receivedAt");
            },
            args.toArray()
        );
    }

    public void summaries(
        ArrayNode target,
        DashboardOwnerReadRequest request,
        List<UUID> ids,
        Instant from,
        Instant to
    ) {
        if (request.metrics().isEmpty()) {
            return;
        }
        List<Object> args = new ArrayList<>(ids);
        args.add(request.accountId());
        args.add(Timestamp.from(from));
        args.add(Timestamp.from(to));
        args.addAll(request.metrics());
        jdbc.query(
            """
            SELECT metric_name,unit,count(*) sample_count,count(DISTINCT device_id) device_count,
            min(metric_value) minimum,max(metric_value) maximum,avg(metric_value) mean,
            percentile_cont(0.95) WITHIN GROUP(ORDER BY metric_value) p95,
            (array_agg(recorded_at ORDER BY metric_value,recorded_at,source_id))[1] minimum_at,
            (array_agg(recorded_at ORDER BY metric_value DESC,recorded_at,source_id))[1] maximum_at,
            max(recorded_at) measured_at,max(received_at) received_at
            FROM telemetry.measurements WHERE device_id IN (
            """ +
                placeholders(ids.size()) +
                """
                ) AND (account_id=? OR account_id IS NULL) AND recorded_at>=? AND recorded_at<?
                AND metric_name IN (
                """ +
                placeholders(request.metrics().size()) +
                """
                ) AND metric_value BETWEEN -1e308 AND 1e308 GROUP BY metric_name,unit ORDER BY metric_name,unit
                """,
            row -> {
                ObjectNode summary = target
                    .addObject()
                    .put("metric", row.getString("metric_name"))
                    .put("unit", row.getString("unit"))
                    .put("sampleCount", row.getLong("sample_count"))
                    .put("deviceCount", row.getLong("device_count"));
                for (String column : List.of("minimum", "maximum", "mean", "p95")) {
                    number(summary, row, column);
                }
                time(summary, row, "minimum_at", "minimumAt");
                time(summary, row, "maximum_at", "maximumAt");
                time(summary, row, "measured_at", "measuredAt");
                time(summary, row, "received_at", "receivedAt");
            },
            args.toArray()
        );
    }

    public void quality(ObjectNode result, DashboardOwnerReadRequest request, List<UUID> ids) {
        List<Object> args = new ArrayList<>(ids);
        args.add(request.accountId());
        args.add(Timestamp.from(request.time().from()));
        args.add(Timestamp.from(request.time().to()));
        ObjectNode measurements = result.putObject("measurementQualityCounts");
        jdbc.query(
            "SELECT quality,count(*) count FROM telemetry.measurements WHERE device_id IN (" +
                placeholders(ids.size()) +
                ") AND (account_id=? OR account_id IS NULL) AND recorded_at>=? AND recorded_at<? AND metric_name<>'_legacy' GROUP BY quality",
            row -> {
                measurements.put(
                    row.getString("quality") == null ? "UNSPECIFIED" : row.getString("quality"),
                    row.getLong("count")
                );
            },
            args.toArray()
        );
        ObjectNode flags = result.putObject("validationFlagCounts");
        jdbc.query(
            "SELECT flag,count(*) count FROM telemetry_quality_flags WHERE device_id IN (" +
                placeholders(ids.size()) +
                ") AND (account_id=? OR account_id IS NULL) AND created_at>=? AND created_at<? GROUP BY flag",
            row -> {
                flags.put(row.getString("flag"), row.getLong("count"));
            },
            args.toArray()
        );
        result.put("validationFlagTimeBasis", "RECEIPT_CREATED_AT");
    }

    public ObjectNode series(
        DashboardOwnerReadRequest request,
        DashboardOwnerReadRequest.Series selection
    ) {
        Instant from = request.time().from();
        Instant to = request.time().to();
        ObjectNode result = mapper
            .createObjectNode()
            .put("deviceId", selection.deviceId().toString())
            .put("metric", selection.metric())
            .put("mode", DisplayAggregation.MIN_MAX_ENVELOPE.name())
            .put("displayBucketLimit", DISPLAY_BUCKETS);
        ArrayNode buckets = result.putArray("buckets");
        jdbc.query(
            """
            WITH raw AS (
              SELECT recorded_at,metric_value,unit,source_id,
              lag(recorded_at) OVER(PARTITION BY source_id ORDER BY recorded_at) previous_at
              FROM telemetry.measurements WHERE device_id=? AND metric_name=? AND (account_id=? OR account_id IS NULL)
              AND recorded_at>=? AND recorded_at<? AND metric_value BETWEEN -1e308 AND 1e308
            ), cadence AS (
              SELECT source_id,CASE WHEN count(*) FILTER(WHERE recorded_at>previous_at)>=3 THEN greatest(60,
              percentile_cont(0.5) WITHIN GROUP(ORDER BY extract(epoch FROM recorded_at-previous_at))
              FILTER(WHERE recorded_at>previous_at)*3) ELSE 900 END seconds FROM raw GROUP BY source_id
            ), bins AS (
              SELECT raw.*,least(199,floor(extract(epoch FROM recorded_at-?)/?*200)) bucket,
              extract(epoch FROM recorded_at-previous_at)>cadence.seconds is_gap FROM raw JOIN cadence
              ON raw.source_id IS NOT DISTINCT FROM cadence.source_id
            ) SELECT bucket,unit,count(*) sample_count,min(metric_value) minimum,max(metric_value) maximum,avg(metric_value) mean,
            min(recorded_at) first_at,max(recorded_at) last_at,
            (array_agg(metric_value ORDER BY recorded_at,source_id))[1] first_value,
            (array_agg(metric_value ORDER BY recorded_at DESC,source_id DESC))[1] last_value,
            (array_agg(recorded_at ORDER BY metric_value,recorded_at,source_id))[1] minimum_at,
            (array_agg(recorded_at ORDER BY metric_value DESC,recorded_at,source_id))[1] maximum_at,
            count(*) FILTER(WHERE is_gap) gap_count FROM bins GROUP BY bucket,unit ORDER BY bucket,unit
            """,
            row -> {
                ObjectNode bucket = buckets
                    .addObject()
                    .put("index", row.getInt("bucket"))
                    .put("unit", row.getString("unit"))
                    .put("sampleCount", row.getLong("sample_count"))
                    .put("gapCount", row.getLong("gap_count"));
                for (String column : List.of(
                    "minimum",
                    "maximum",
                    "mean",
                    "first_value",
                    "last_value"
                )) {
                    number(bucket, row, column);
                }
                time(bucket, row, "first_at", "firstAt");
                time(bucket, row, "last_at", "lastAt");
                time(bucket, row, "minimum_at", "minimumAt");
                time(bucket, row, "maximum_at", "maximumAt");
            },
            selection.deviceId(),
            selection.metric(),
            request.accountId(),
            Timestamp.from(from),
            Timestamp.from(to),
            Timestamp.from(from),
            Duration.between(from, to).toNanos() / 1_000_000_000.0
        );
        ArrayNode states = booleanStates(request, selection);
        if (!states.isEmpty() && states.size() <= MAX_BOOLEAN_STATES) {
            result.put("mode", DisplayAggregation.MEASURED_STATES.name()).put("unit", "boolean");
            result.set("points", states);
        }
        return result;
    }

    /** One state more than a graph may show, so that the caller sees the excess. */
    private ArrayNode booleanStates(
        DashboardOwnerReadRequest request,
        DashboardOwnerReadRequest.Series selection
    ) {
        ArrayNode states = mapper.createArrayNode();
        if (catalog.find(selection.metric()).isPresent()) {
            return states;
        }
        jdbc.query(
            "SELECT recorded_at,metric_value FROM telemetry.measurements WHERE device_id=? AND metric_name=?" +
                " AND (account_id=? OR account_id IS NULL) AND unit='boolean' AND recorded_at>=? AND recorded_at<?" +
                " ORDER BY recorded_at,source_id LIMIT 1001",
            row -> {
                states
                    .addObject()
                    .put("timestamp", row.getTimestamp("recorded_at").toInstant().toString())
                    .put("value", row.getDouble("metric_value"));
            },
            selection.deviceId(),
            selection.metric(),
            request.accountId(),
            Timestamp.from(request.time().from()),
            Timestamp.from(request.time().to())
        );
        return states;
    }

    private void number(ObjectNode node, ResultSet row, String column) throws SQLException {
        double value = row.getDouble(column);
        if (row.wasNull() || !Double.isFinite(value)) {
            node.putNull(column);
        } else {
            node.put(column, value);
        }
    }

    private void time(
        ObjectNode node,
        ResultSet row,
        String column,
        String field
    ) throws SQLException {
        Timestamp value = row.getTimestamp(column);
        if (value == null) {
            node.putNull(field);
        } else {
            node.put(field, value.toInstant().toString());
        }
    }

    private String placeholders(int count) {
        return String.join(",", Collections.nCopies(count, "?"));
    }
}
