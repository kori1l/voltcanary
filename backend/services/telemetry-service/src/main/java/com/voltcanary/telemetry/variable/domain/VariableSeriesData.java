package com.voltcanary.telemetry.variable.domain;

import com.voltcanary.common.events.telemetry.VariableOrigin;
import com.voltcanary.common.events.telemetry.VariableUnit;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** What a stored variable series consists of. */
public final class VariableSeriesData {

    private VariableSeriesData() {}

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
}
