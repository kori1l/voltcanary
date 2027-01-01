package com.voltcanary.telemetry.variable;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.telemetry.domain.TelemetryFailure;
import com.voltcanary.telemetry.variable.domain.VariableAggregationMode;
import com.voltcanary.telemetry.variable.domain.VariableSeriesData.Descriptor;
import com.voltcanary.telemetry.variable.domain.VariableSeriesData.LineageOutcome;
import com.voltcanary.telemetry.variable.domain.VariableSeriesData.Point;
import com.voltcanary.telemetry.variable.domain.VariableSeriesData.Series;
import com.voltcanary.telemetry.variable.domain.VariableSeriesPolicy;
import com.voltcanary.telemetry.variable.domain.VariableSeriesReducer;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class VariableSeriesQueries {

    private final VariableSeriesRepository repository;

    public List<Descriptor> descriptors(UUID device) {
        return repository.descriptors(device);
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
        List<Point> fetched = repository.points(
            new VariableSeriesRepository.Range(device, source, variable, from, to),
            cursor,
            bucketSeconds,
            reducer,
            limit + VariableSeriesPolicy.NEXT_PAGE_PROBE_ROWS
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
        return new Series(
            device,
            variable,
            source,
            descriptor.metricToken(),
            descriptor.unit(),
            repository.latest(device, source, variable),
            false,
            null,
            VariableAggregationMode.LATEST
        );
    }

    public List<LineageOutcome> outcomes(UUID device, UUID source) {
        return repository.outcomes(device, source);
    }
}
