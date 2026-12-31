package com.voltcanary.telemetry.service;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.telemetry.domain.DisplayAggregation;
import com.voltcanary.telemetry.domain.MetricCatalog;
import com.voltcanary.telemetry.domain.MetricSeries;
import com.voltcanary.telemetry.domain.ObservationFreshness;
import com.voltcanary.telemetry.domain.TelemetryEnvelope;
import com.voltcanary.telemetry.domain.TelemetryFailure;
import com.voltcanary.telemetry.domain.TelemetryMeasurement;
import com.voltcanary.telemetry.dto.DeviceMetricsResponse;
import com.voltcanary.telemetry.dto.TelemetryChartPointResponse;
import com.voltcanary.telemetry.dto.TelemetryChartResponse;
import com.voltcanary.telemetry.dto.TelemetryEnvelopeResponse;
import com.voltcanary.telemetry.dto.TelemetryExportResponse;
import com.voltcanary.telemetry.dto.TelemetryLatestResponse;
import com.voltcanary.telemetry.dto.TelemetryMetricResponse;
import com.voltcanary.telemetry.dto.TelemetryQualityResponse;
import com.voltcanary.telemetry.dto.TelemetryReadingResponse;
import com.voltcanary.telemetry.repository.TelemetryEnvelopeRepository;
import com.voltcanary.telemetry.repository.TelemetryMeasurementRepository;
import com.voltcanary.telemetry.repository.TelemetryQualityFlagRepository;
import com.voltcanary.telemetry.repository.TelemetryReadingRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.DoubleSummaryStatistics;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class TelemetryQueryService {

    private static final String STATE_UNIT = "boolean";
    private static final long MAX_MEASURED_STATES = 1_000;

    private final TelemetryMeasurementRepository measurementRepository;
    private final TelemetryReadingRepository readingRepository;
    private final TelemetryQualityFlagRepository qualityFlagRepository;
    private final MetricCatalog metricCatalog;
    private final TelemetryEnvelopeRepository envelopes;
    private final Clock clock;

    public ObservationFreshness freshness(
        UUID accountId,
        UUID deviceId,
        UUID dataSourceId,
        long configVersion,
        String metric
    ) {
        return measurementRepository.freshness(
            accountId,
            deviceId,
            dataSourceId,
            configVersion,
            metric,
            clock.instant()
        );
    }

    public List<TelemetryReadingResponse> getReadings(UUID deviceId) {
        return readingRepository
            .findTop100ByDeviceIdOrderByRecordedAtDesc(deviceId)
            .stream()
            .map(reading ->
                new TelemetryReadingResponse(
                    reading.getId(),
                    reading.getDeviceId(),
                    reading.getSourceId(),
                    reading.getRecordedAt(),
                    reading.getReceivedAt(),
                    reading.getMetricsJson()
                )
            )
            .toList();
    }

    public TelemetryEnvelopeResponse envelope(
        UUID deviceId,
        String metric,
        Instant from,
        Instant to,
        int buckets
    ) {
        var evidence = envelopes.read(deviceId, metric, from, to, buckets);
        boolean measuredStates =
            STATE_UNIT.equals(measurementRepository.findUnit(deviceId, metric)) &&
            evidence.summary().count() <= MAX_MEASURED_STATES;
        return new TelemetryEnvelopeResponse(
            deviceId,
            metric,
            measuredStates
                ? measuredPoints(deviceId, metric, from, to)
                : displayPoints(evidence.buckets()),
            evidence.summary().count(),
            measuredStates
                ? DisplayAggregation.MEASURED_STATES
                : DisplayAggregation.MIN_MAX_ENVELOPE,
            measuredStates ? null : evidence.buckets(),
            evidence.summary(),
            evidence.qualityCounts()
        );
    }

    /** First, last, lowest and highest value of every bucket, in time order. */
    private static List<TelemetryChartPointResponse> displayPoints(
        List<TelemetryEnvelope.Bucket> buckets
    ) {
        TreeMap<Instant, Double> points = new TreeMap<>();
        for (TelemetryEnvelope.Bucket bucket : buckets) {
            points.put(bucket.firstAt(), bucket.firstValue());
            points.put(bucket.lastAt(), bucket.lastValue());
            points.put(bucket.minAt(), bucket.min());
            points.put(bucket.maxAt(), bucket.max());
        }
        return points
            .entrySet()
            .stream()
            .map(point -> new TelemetryChartPointResponse(point.getKey(), point.getValue()))
            .toList();
    }

    public Optional<TelemetryReadingResponse> getLatest(UUID deviceId) {
        return readingRepository
            .findFirstByDeviceIdOrderByRecordedAtDesc(deviceId)
            .map(reading ->
                new TelemetryReadingResponse(
                    reading.getId(),
                    reading.getDeviceId(),
                    reading.getSourceId(),
                    reading.getRecordedAt(),
                    reading.getReceivedAt(),
                    reading.getMetricsJson()
                )
            );
    }

    public Optional<TelemetryLatestResponse> latestMeasurements(UUID deviceId) {
        return latestMeasurements(deviceId, null);
    }

    public Optional<TelemetryLatestResponse> latestMeasurements(UUID deviceId, String metric) {
        var latest =
            metric == null
                ? measurementRepository.latestTimestamp(deviceId)
                : measurementRepository.latestTimestamp(deviceId, metric);
        return latest.map(timestamp -> {
            Map<String, Double> readings = new LinkedHashMap<>();
            var measurements =
                metric == null
                    ? measurementRepository.findByDeviceIdAndTimestamp(deviceId, timestamp)
                    : measurementRepository.findByDeviceIdTimestampAndMetric(
                          deviceId,
                          timestamp,
                          metric
                      );
            if (
                metric != null &&
                measurements
                    .stream()
                    .map(measurement ->
                        Map.entry(
                            measurement.metricValue(),
                            Objects.toString(measurement.unit(), "")
                        )
                    )
                    .distinct()
                    .count() > 1
            ) {
                throw new ApplicationFailure(
                    TelemetryFailure.LATEST_METRIC_AMBIGUOUS,
                    "Latest metric has conflicting source observations"
                );
            }
            measurements.forEach(measurement ->
                readings.put(measurement.metricName(), measurement.metricValue())
            );
            return new TelemetryLatestResponse(deviceId, readings, timestamp);
        });
    }

    public TelemetryChartResponse chart(
        UUID deviceId,
        String metric,
        Instant from,
        Instant to,
        String interval
    ) {
        List<TelemetryChartPointResponse> points =
            interval == null || interval.isBlank()
                ? measuredPoints(deviceId, metric, from, to)
                : aggregateSeries(deviceId, metric, from, to, parseInterval(interval));
        return new TelemetryChartResponse(deviceId, metric, points);
    }

    private List<TelemetryChartPointResponse> measuredPoints(
        UUID deviceId,
        String metric,
        Instant from,
        Instant to
    ) {
        return measurementRepository
            .findSeries(deviceId, metric, from, to)
            .stream()
            .map(value -> new TelemetryChartPointResponse(value.recordedAt(), value.metricValue()))
            .toList();
    }

    public TelemetryExportResponse export(
        UUID deviceId,
        String metric,
        Instant from,
        Instant to,
        Instant cursor,
        String cursorSourceId,
        int limit
    ) {
        List<TelemetryMeasurement> page = measurementRepository.findSeriesPage(
            deviceId,
            metric,
            from,
            to,
            cursor,
            cursorSourceId,
            limit + 1
        );
        List<TelemetryMeasurement> visible = page.size() > limit ? page.subList(0, limit) : page;
        List<TelemetryChartPointResponse> points = visible
            .stream()
            .map(measurement ->
                new TelemetryChartPointResponse(
                    measurement.recordedAt(),
                    measurement.metricValue(),
                    measurement.sourceId(),
                    measurement.quality().name()
                )
            )
            .toList();
        String nextCursor = page.size() > limit ? visible.getLast().recordedAt().toString() : null;
        return new TelemetryExportResponse(
            deviceId,
            metric,
            points,
            nextCursor,
            page.size() > limit ? visible.getLast().sourceId() : null
        );
    }

    public List<TelemetryQualityResponse> getQuality(UUID deviceId) {
        return qualityFlagRepository
            .findByDeviceIdOrderByCreatedAtDesc(deviceId)
            .stream()
            .map(flag ->
                new TelemetryQualityResponse(
                    flag.getId(),
                    flag.getReadingId(),
                    flag.getDeviceId(),
                    flag.getFlag().name(),
                    flag.getMessage(),
                    flag.getCreatedAt()
                )
            )
            .toList();
    }

    public List<TelemetryMetricResponse> getMetrics(UUID deviceId) {
        return getMetrics(deviceId, null, null);
    }

    public List<TelemetryMetricResponse> getMetrics(UUID deviceId, Instant from, Instant to) {
        return getMetrics(List.of(deviceId), from, to).getFirst().metrics();
    }

    /** One answer for every device, in the given order. */
    public List<DeviceMetricsResponse> getMetrics(List<UUID> deviceIds, Instant from, Instant to) {
        Map<UUID, List<String>> present = measurementRepository.findMetricNames(
            deviceIds,
            from,
            to
        );
        List<MetricSeries> unknown = new ArrayList<>();
        present.forEach((device, metrics) ->
            metrics
                .stream()
                .filter(metric -> !metricCatalog.isSupported(metric))
                .forEach(metric -> unknown.add(new MetricSeries(device, metric)))
        );
        Map<MetricSeries, String> units = measurementRepository.findUnits(unknown);
        return deviceIds
            .stream()
            .map(device ->
                new DeviceMetricsResponse(
                    device,
                    present
                        .getOrDefault(device, List.of())
                        .stream()
                        .sorted()
                        .map(metric -> metric(new MetricSeries(device, metric), units))
                        .toList()
                )
            )
            .toList();
    }

    private TelemetryMetricResponse metric(MetricSeries series, Map<MetricSeries, String> units) {
        var definition = metricCatalog
            .find(series.metric())
            .orElseGet(() -> MetricCatalog.MetricDefinition.unbounded(units.get(series)));
        boolean state = STATE_UNIT.equals(definition.unit());
        return new TelemetryMetricResponse(
            series.metric(),
            definition.unit(),
            state ? STATE_UNIT : definition.type(),
            state ? 0 : definition.min(),
            state ? 1 : definition.max(),
            displayName(series.metric())
        );
    }

    /** One answer for every series, in the given order. */
    public List<TelemetryChartResponse> charts(
        List<MetricSeries> series,
        Instant from,
        Instant to
    ) {
        var found = measurementRepository.findSeries(series, from, to);
        return series
            .stream()
            .map(item ->
                new TelemetryChartResponse(
                    item.deviceId(),
                    item.metric(),
                    found
                        .getOrDefault(item, List.of())
                        .stream()
                        .map(value ->
                            new TelemetryChartPointResponse(value.recordedAt(), value.value())
                        )
                        .toList()
                )
            )
            .toList();
    }

    /**
     * Averages in Java, value by value. The database rounds and orders its average differently, so
     * the last digits of existing charts would change.
     */
    private List<TelemetryChartPointResponse> aggregateSeries(
        UUID deviceId,
        String metric,
        Instant from,
        Instant to,
        Duration interval
    ) {
        long bucketMillis = Math.max(1, interval.toMillis());
        Map<Long, DoubleSummaryStatistics> buckets = new LinkedHashMap<>();
        measurementRepository.forEachValue(deviceId, metric, from, to, (recordedAt, value) ->
            buckets
                .computeIfAbsent(
                    (recordedAt.toEpochMilli() / bucketMillis) * bucketMillis,
                    ignored -> new DoubleSummaryStatistics()
                )
                .accept(value)
        );
        return buckets
            .entrySet()
            .stream()
            .map(bucket ->
                new TelemetryChartPointResponse(
                    Instant.ofEpochMilli(bucket.getKey()),
                    bucket.getValue().getAverage()
                )
            )
            .toList();
    }

    private Duration parseInterval(String interval) {
        if (interval.endsWith("m")) {
            return Duration.ofMinutes(Long.parseLong(interval.substring(0, interval.length() - 1)));
        }
        if (interval.endsWith("h")) {
            return Duration.ofHours(Long.parseLong(interval.substring(0, interval.length() - 1)));
        }
        if (interval.endsWith("s")) {
            return Duration.ofSeconds(Long.parseLong(interval.substring(0, interval.length() - 1)));
        }
        return Duration.parse(interval);
    }

    private String displayName(String metricName) {
        return switch (metricName) {
            case "activePowerW" -> "Active power";
            case "voltageV" -> "Voltage";
            case "currentA" -> "Current";
            case "energyWh" -> "Energy";
            case "rssi" -> "Signal strength";
            case "temperatureC" -> "Temperature";
            case "vibrationMmS" -> "Vibration";
            case "runtimeHours" -> "Runtime";
            case "powerFactor" -> "Power factor";
            case "frequencyHz" -> "Frequency";
            default -> metricName;
        };
    }
}
