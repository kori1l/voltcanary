package com.voltcanary.telemetry.service;

import com.voltcanary.common.events.telemetry.ConfiguredFields;
import com.voltcanary.common.events.telemetry.TelemetryFieldType;
import com.voltcanary.common.events.telemetry.TelemetryReceivedEvent;
import com.voltcanary.telemetry.domain.MetricCatalog;
import com.voltcanary.telemetry.domain.QualityFlag;
import com.voltcanary.telemetry.domain.TelemetryMeasurement;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Turns the metrics of one event into measurements and leaves out values that are not valid. */
@Component
@RequiredArgsConstructor
public class TelemetryNormalizer {

    /** Name under which an event carries its transport context. */
    static final String TRANSPORT_KEY = "transport";

    private static final String INVALID_METRIC = "invalid_metric";
    private static final String STATE_UNIT = "boolean";
    private static final double STATE_ON = 1;
    private static final double STATE_OFF = 0;

    private final MetricCatalog metricCatalog;
    private final TelemetryProcessingMetrics metrics;
    private final Clock clock;

    /** @param flags receives the problems of the values that were left out */
    public List<TelemetryMeasurement> measurements(
        TelemetryReceivedEvent event,
        Set<QualityFlag> flags
    ) {
        Instant createdAt = clock.instant();
        Instant receivedAt = event.receivedAt() == null ? createdAt : event.receivedAt();
        List<TelemetryMeasurement> measurements = new ArrayList<>();
        for (var entry : event.metrics().entrySet()) {
            // Context is projected with GPS and is not numeric analytics.
            if (
                TRANSPORT_KEY.equals(entry.getKey()) || ConfiguredFields.KEY.equals(entry.getKey())
            ) {
                continue;
            }
            var definition = metricCatalog.find(entry.getKey()).orElse(null);
            if (accepted(definition, entry.getValue(), flags)) {
                measurements.add(
                    measurement(
                        event,
                        entry.getKey(),
                        ((Number) entry.getValue()).doubleValue(),
                        definition.unit(),
                        receivedAt,
                        createdAt
                    )
                );
            }
        }
        for (var entry : ConfiguredFields.values(event.metrics()).entrySet()) {
            var field = entry.getValue();
            boolean state = TelemetryFieldType.BOOLEAN.wireValue().equals(
                field.get(ConfiguredFields.TYPE)
            );
            boolean number = TelemetryFieldType.NUMBER.wireValue().equals(
                field.get(ConfiguredFields.TYPE)
            );
            if ((!state && !number) || event.metrics().containsKey(entry.getKey())) {
                continue;
            }
            Object value = field.get(ConfiguredFields.VALUE);
            measurements.add(
                measurement(
                    event,
                    entry.getKey(),
                    state ? stateValue(value) : ((Number) value).doubleValue(),
                    state ? STATE_UNIT : (String) field.get(ConfiguredFields.UNIT),
                    receivedAt,
                    createdAt
                )
            );
        }
        return measurements;
    }

    /** Known numeric metrics as they were received. */
    public Map<String, Object> numericMetrics(TelemetryReceivedEvent event) {
        Map<String, Object> numeric = new LinkedHashMap<>();
        event.metrics().forEach((name, value) -> {
            if (value instanceof Number && metricCatalog.isSupported(name)) {
                numeric.put(name, value);
            }
        });
        return numeric;
    }

    private boolean accepted(
        MetricCatalog.MetricDefinition definition,
        Object value,
        Set<QualityFlag> flags
    ) {
        if (definition == null) {
            return rejected(flags, QualityFlag.INVALID_VALUE, "unsupported_metric");
        }
        if (!(value instanceof Number number)) {
            return rejected(flags, QualityFlag.INVALID_VALUE, "non_numeric");
        }
        if (!Double.isFinite(number.doubleValue())) {
            return rejected(flags, QualityFlag.INVALID_VALUE, "non_finite");
        }
        if (!definition.accepts(number.doubleValue())) {
            return rejected(flags, QualityFlag.OUT_OF_RANGE, "out_of_range");
        }
        return true;
    }

    private boolean rejected(Set<QualityFlag> flags, QualityFlag flag, String outcome) {
        flags.add(flag);
        metrics.event(INVALID_METRIC, outcome);
        return false;
    }

    private static double stateValue(Object value) {
        return Boolean.TRUE.equals(value) ? STATE_ON : STATE_OFF;
    }

    private static TelemetryMeasurement measurement(
        TelemetryReceivedEvent event,
        String name,
        double value,
        String unit,
        Instant receivedAt,
        Instant createdAt
    ) {
        return new TelemetryMeasurement(
            event.deviceId(),
            event.sourceId(),
            event.timestamp(),
            name,
            value,
            unit,
            QualityFlag.OK,
            receivedAt,
            createdAt
        );
    }
}
