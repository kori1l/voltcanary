package com.voltcanary.telemetry.variable;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.common.web.DashboardOwnerReadRequest;
import com.voltcanary.telemetry.domain.DisplayAggregation;
import com.voltcanary.telemetry.variable.domain.VariableSeriesPolicy;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class VariableDashboardSeries {

    /** A result column and the field it fills in a bucket. */
    private record BinField(String column, String name) {}

    private static final List<BinField> NUMBERS = List.of(
        new BinField("sample_count", "sampleCount"),
        new BinField("minimum", "minimum"),
        new BinField("maximum", "maximum"),
        new BinField("mean", "mean"),
        new BinField("first_value", "first_value"),
        new BinField("last_value", "last_value"),
        new BinField("gap_count", "gapCount")
    );
    private static final List<BinField> TIMES = List.of(
        new BinField("first_at", "firstAt"),
        new BinField("last_at", "lastAt"),
        new BinField("minimum_at", "minimumAt"),
        new BinField("maximum_at", "maximumAt")
    );

    private final VariableSeriesRepository repository;
    private final ObjectMapper mapper;
    private final VariableSeriesQueries queries;

    public List<ObjectNode> read(
        DashboardOwnerReadRequest request,
        DashboardOwnerReadRequest.Series selection
    ) {
        if (selection.variableId() == null || selection.dataSourceId() == null) {
            throw new IllegalArgumentException("Explicit variable source required");
        }
        var descriptor = queries.descriptor(
            selection.deviceId(),
            selection.dataSourceId(),
            selection.variableId()
        );
        if (!descriptor.metricToken().equals(selection.metric())) {
            throw new IllegalArgumentException("Variable metric identity mismatch");
        }
        var grouped = new LinkedHashMap<String, ObjectNode>();
        long seconds = Math.max(
            VariableSeriesPolicy.MIN_RANGE_SECONDS,
            Duration.between(request.time().from(), request.time().to()).getSeconds()
        );
        var bins = repository.displayBins(request, selection, seconds);
        if (bins.size() > VariableSeriesPolicy.DISPLAY_BUCKETS) {
            throw new IllegalArgumentException(
                "Variable graph exceeds revision/bucket budget; narrow the range"
            );
        }
        for (var bin : bins) {
            int revision = ((Number) bin.get("revision")).intValue();
            long generation = ((Number) bin.get("bundle_generation")).longValue();
            var series = grouped.computeIfAbsent(revision + ":" + generation, version ->
                emptySeries(selection, descriptor.label(), revision, generation)
            );
            addBucket(series.withArray("buckets"), bin);
        }
        return List.copyOf(grouped.values());
    }

    private ObjectNode emptySeries(
        DashboardOwnerReadRequest.Series selection,
        String label,
        int revision,
        long generation
    ) {
        var result = mapper
            .createObjectNode()
            .put("deviceId", selection.deviceId().toString())
            .put("metric", selection.metric())
            .put("variableId", selection.variableId().toString())
            .put("dataSourceId", selection.dataSourceId().toString())
            .put("revision", revision)
            .put("generation", generation)
            .put("label", label + " · v" + revision)
            .put("mode", DisplayAggregation.MIN_MAX_ENVELOPE.name())
            .put("displayBucketLimit", VariableSeriesPolicy.DISPLAY_BUCKETS)
            .put("gapPolicy", VariableSeriesPolicy.DISPLAY_GAP_POLICY);
        result.putArray("buckets");
        return result;
    }

    private void addBucket(ArrayNode buckets, Map<String, Object> bin) {
        var bucket = buckets
            .addObject()
            .put("index", ((Number) bin.get("bucket")).intValue())
            .put("unit", bin.get("unit").toString());
        for (var field : NUMBERS) {
            bucket.put(field.name(), ((Number) bin.get(field.column())).doubleValue());
        }
        for (var field : TIMES) {
            Object value = bin.get(field.column());
            Instant time =
                value instanceof Timestamp timestamp
                    ? timestamp.toInstant()
                    : ((OffsetDateTime) value).toInstant();
            bucket.put(field.name(), time.toString());
        }
    }

    public ObjectNode metadata(DashboardOwnerReadRequest.Series selection) {
        var descriptor = queries.descriptor(
            selection.deviceId(),
            selection.dataSourceId(),
            selection.variableId()
        );
        if (!descriptor.metricToken().equals(selection.metric())) {
            throw new IllegalArgumentException("Variable metric identity mismatch");
        }
        return mapper
            .createObjectNode()
            .put("key", descriptor.metricToken())
            .put("unit", descriptor.unit().symbol())
            .put("label", descriptor.label())
            .put("variableId", descriptor.variableId().toString())
            .put("dataSourceId", descriptor.dataSourceId().toString());
    }
}
