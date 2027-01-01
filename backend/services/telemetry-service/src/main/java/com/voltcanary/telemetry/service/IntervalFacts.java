package com.voltcanary.telemetry.service;

import com.voltcanary.telemetry.domain.QualityFlag;
import com.voltcanary.telemetry.domain.TelemetryMeasurement;
import com.voltcanary.telemetry.dto.IntervalEvidence.Exceedance;
import com.voltcanary.telemetry.dto.IntervalEvidence.Gap;
import com.voltcanary.telemetry.dto.IntervalEvidence.Point;
import com.voltcanary.telemetry.dto.IntervalEvidence.Series;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;

/** Describes ordered measurements without interpolation or a guess about their cause. */
final class IntervalFacts {

    private IntervalFacts() {}

    private record Key(String source, String unit) {}

    static List<Series> describe(
        List<TelemetryMeasurement> ordered,
        Instant from,
        Instant to,
        Double threshold
    ) {
        var groups = new LinkedHashMap<Key, List<TelemetryMeasurement>>();
        for (var value : ordered) {
            groups
                .computeIfAbsent(
                    new Key(value.sourceId(), Objects.requireNonNullElse(value.unit(), "")),
                    ignored -> new ArrayList<>()
                )
                .add(value);
        }
        return groups
            .entrySet()
            .stream()
            .map(group -> series(group.getKey(), group.getValue(), from, to, threshold))
            .toList();
    }

    private static Series series(
        Key key,
        List<TelemetryMeasurement> all,
        Instant from,
        Instant to,
        Double threshold
    ) {
        var values = all
            .stream()
            .filter(value -> value.quality() == QualityFlag.OK)
            .toList();
        long rejected = all.size() - values.size();
        if (values.isEmpty()) {
            return new Series(
                key.source(),
                key.unit(),
                0,
                rejected,
                null,
                null,
                null,
                null,
                new Gap(from, to),
                null
            );
        }
        var byValue = Comparator.comparingDouble(TelemetryMeasurement::metricValue);
        return new Series(
            key.source(),
            key.unit(),
            values.size(),
            rejected,
            point(values.getFirst()),
            point(values.stream().min(byValue).orElseThrow()),
            point(values.stream().min(byValue.reversed()).orElseThrow()),
            point(values.getLast()),
            longestGap(values, from, to),
            above(values, threshold)
        );
    }

    private static Gap longestGap(List<TelemetryMeasurement> values, Instant from, Instant to) {
        var longest = new Gap(from, values.getFirst().recordedAt());
        for (int index = 1; index <= values.size(); index++) {
            var next = index == values.size() ? to : values.get(index).recordedAt();
            var gap = new Gap(values.get(index - 1).recordedAt(), next);
            if (length(gap).compareTo(length(longest)) > 0) {
                longest = gap;
            }
        }
        return longest;
    }

    private static Duration length(Gap gap) {
        return Duration.between(gap.from(), gap.to());
    }

    private static Exceedance above(List<TelemetryMeasurement> values, Double threshold) {
        if (threshold == null) {
            return null;
        }
        var exceeding = values
            .stream()
            .filter(value -> value.metricValue() > threshold)
            .toList();
        return exceeding.isEmpty()
            ? new Exceedance(0, null, null)
            : new Exceedance(
                  exceeding.size(),
                  exceeding.getFirst().recordedAt(),
                  exceeding.getLast().recordedAt()
              );
    }

    private static Point point(TelemetryMeasurement value) {
        return new Point(value.metricValue(), value.recordedAt());
    }
}
