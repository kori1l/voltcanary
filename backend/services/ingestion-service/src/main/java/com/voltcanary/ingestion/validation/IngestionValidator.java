package com.voltcanary.ingestion.validation;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.events.telemetry.ConfiguredFields;
import com.voltcanary.common.events.telemetry.GpsMetrics;
import com.voltcanary.ingestion.canonical.IncomingTelemetryMessage;
import com.voltcanary.ingestion.config.IngestionProperties;
import com.voltcanary.ingestion.failure.IngestionFailure;
import java.time.Clock;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class IngestionValidator {

    private final IngestionProperties properties;
    private final Clock clock;
    private final IngestionMetricCatalog metricCatalog;

    public void validate(IncomingTelemetryMessage message) {
        validate(message, false);
    }

    public void validate(IncomingTelemetryMessage message, boolean allowMissingConfiguredInputs) {
        validateEnvelope(message);
        validateMetrics(message, allowMissingConfiguredInputs);
    }

    public void validateEnvelope(IncomingTelemetryMessage message) {
        if (message.sourceId() == null || message.sourceId().isBlank()) {
            throw new ApplicationFailure(IngestionFailure.INVALID_READING, "sourceId is required");
        }
        if (message.sourceId().length() > properties.getMaxSourceIdLength()) {
            throw new ApplicationFailure(
                IngestionFailure.INVALID_READING,
                "sourceId exceeds configured length limit"
            );
        }
        if (message.occurredAt() == null) {
            throw new ApplicationFailure(IngestionFailure.INVALID_READING, "timestamp is required");
        }
        Instant now = clock.instant();
        Instant nowWithSkew = now.plus(properties.getMaxFutureSkew());
        Instant oldestAccepted = now.minus(properties.getMaxBackfillAge());
        if (
            message.occurredAt().isBefore(properties.getMinAcceptedTimestamp()) ||
            (!message.historicalImport() && message.occurredAt().isBefore(oldestAccepted)) ||
            message.occurredAt().isAfter(nowWithSkew)
        ) {
            throw new ApplicationFailure(
                IngestionFailure.INVALID_READING,
                "Invalid telemetry timestamp"
            );
        }
        if (message.metrics() == null || message.metrics().isEmpty()) {
            throw new ApplicationFailure(IngestionFailure.INVALID_READING, "metrics are required");
        }
        if (message.metrics().size() > properties.getMaxMetricsPerReading()) {
            throw new ApplicationFailure(
                IngestionFailure.INVALID_READING,
                "Too many metrics in telemetry reading"
            );
        }
    }

    private void validateMetrics(
        IncomingTelemetryMessage message,
        boolean allowMissingConfiguredInputs
    ) {
        if (!GpsMetrics.valid(message.metrics())) {
            throw new ApplicationFailure(
                IngestionFailure.INVALID_READING,
                "GPS requires a valid coordinate pair, speed and course"
            );
        }
        boolean hasNumericMetric = !ConfiguredFields.values(message.metrics()).isEmpty();
        for (var entry : message.metrics().entrySet()) {
            if ("transport".equals(entry.getKey()) || "configuredFields".equals(entry.getKey())) {
                continue;
            } // bounded context validated with GPS above
            if (entry.getKey() == null || entry.getKey().isBlank()) {
                throw new ApplicationFailure(
                    IngestionFailure.INVALID_READING,
                    "Metric name must not be blank"
                );
            }
            if (entry.getKey().length() > properties.getMaxMetricNameLength()) {
                throw new ApplicationFailure(
                    IngestionFailure.INVALID_READING,
                    "Metric name exceeds configured length limit"
                );
            }
            Object value = entry.getValue();
            if (value instanceof Number number) {
                IngestionMetricCatalog.MetricDefinition definition = metricCatalog
                    .find(entry.getKey())
                    .orElseThrow(() ->
                        new ApplicationFailure(
                            IngestionFailure.INVALID_READING,
                            "Unsupported metric name"
                        )
                    );
                double doubleValue = number.doubleValue();
                if (Double.isNaN(doubleValue) || Double.isInfinite(doubleValue)) {
                    throw new ApplicationFailure(
                        IngestionFailure.INVALID_READING,
                        "Metric value must be finite"
                    );
                }
                if (!definition.accepts(doubleValue)) {
                    throw new ApplicationFailure(
                        IngestionFailure.INVALID_READING,
                        "Metric value is outside supported range"
                    );
                }
                hasNumericMetric = true;
            } else if (!"relayState".equals(entry.getKey())) {
                throw new ApplicationFailure(
                    IngestionFailure.INVALID_READING,
                    "Metric value must be numeric"
                );
            }
        }
        if (!hasNumericMetric && !allowMissingConfiguredInputs) {
            throw new ApplicationFailure(
                IngestionFailure.INVALID_READING,
                "At least one numeric metric is required"
            );
        }
    }
}
