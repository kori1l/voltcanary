package com.voltcanary.analytics.service;

import com.voltcanary.analytics.domain.MaintenanceWindowReadModel;
import com.voltcanary.analytics.dto.MlInternalDatasetRequest;
import com.voltcanary.analytics.dto.MlMetricSelectionMode;
import com.voltcanary.analytics.telemetry.TelemetryChartResponse;
import com.voltcanary.analytics.telemetry.TelemetrySeries;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Collects what one telemetry selection contains and why a part of it is refused. */
final class TelemetrySelectionCheck {

    private static final String UNAVAILABLE_METRIC = "UNSUPPORTED_OR_UNAVAILABLE_METRIC";
    private static final String NON_FINITE_VALUES = "NON_FINITE_VALUES";
    private static final String INSUFFICIENT_SAMPLES = "INSUFFICIENT_SAMPLES";
    private static final String NO_MATCHING_TELEMETRY = "NO_MATCHING_TELEMETRY";

    private final MlDatasetSupportService support;
    private final MlInternalDatasetRequest request;
    private final int minSamples;
    private final long maxGapSeconds;
    private final MlMetricSelectionMode metricSelectionMode;
    private final List<String> messages = new ArrayList<>();
    private final Map<String, Long> rejectedReasons = new LinkedHashMap<>();
    private final Map<String, Long> mappingStats = new LinkedHashMap<>();
    private final Map<String, Long> coverageByDeviceMetric = new LinkedHashMap<>();
    private final Map<UUID, List<UUID>> maintenanceWindowIdsByDevice = new LinkedHashMap<>();
    private final List<MlDatasetTelemetryRow> extractedRows = new ArrayList<>();
    private long acceptedRows;
    private long rejectedRows;
    private long warnings;
    private long maxSamplingGapObserved;
    private long duplicateTimestamps;
    private long inspectedPoints;

    TelemetrySelectionCheck(MlDatasetSupportService support, MlInternalDatasetRequest request) {
        this.support = support;
        this.request = request;
        minSamples = support.minSamplesPerMetric(request.minSamplesPerMetric());
        maxGapSeconds = support.maxSamplingGapSeconds(request.maxSamplingGapSeconds());
        metricSelectionMode = support.normalizedMetricSelectionMode(request.metricSelectionMode());
    }

    void maintenance(UUID deviceId, List<MaintenanceWindowReadModel> windows) {
        if (windows.isEmpty()) {
            return;
        }
        maintenanceWindowIdsByDevice.put(
            deviceId,
            windows.stream().map(MaintenanceWindowReadModel::getMaintenanceWindowId).toList()
        );
        warnings++;
        messages.add(
            "Device " + deviceId + " overlaps " + windows.size() + " maintenance windows."
        );
    }

    void series(TelemetrySeries series, TelemetryChartResponse readings) {
        if (readings == null) {
            unavailable(series);
            return;
        }
        List<TelemetryChartResponse.Point> points =
            readings.points() == null
                ? List.of()
                : readings
                      .points()
                      .stream()
                      .sorted(Comparator.comparing(TelemetryChartResponse.Point::timestamp))
                      .toList();
        inspectedPoints += points.size();
        duplicateTimestamps += support.duplicateTimestampCount(points);
        long nonFiniteValues = points
            .stream()
            .filter(point -> !Double.isFinite(point.value()))
            .count();
        if (nonFiniteValues > 0) {
            rejectedRows += nonFiniteValues;
            support.increment(rejectedReasons, NON_FINITE_VALUES, nonFiniteValues);
            message(series, " contains " + nonFiniteValues + " non-finite values.");
        } else if (points.size() < minSamples) {
            rejectedRows += minSamples - points.size();
            support.increment(rejectedReasons, INSUFFICIENT_SAMPLES);
            message(series, " has " + points.size() + " samples; minimum is " + minSamples + ".");
        } else {
            accept(series, points);
        }
    }

    private void unavailable(TelemetrySeries series) {
        if (metricSelectionMode == MlMetricSelectionMode.ALL_AVAILABLE) {
            warnings++;
            message(series, " is unavailable in all-available metric mode.");
            return;
        }
        rejectedRows += minSamples;
        support.increment(rejectedReasons, UNAVAILABLE_METRIC);
        message(series, " is unsupported or unavailable in the selected window.");
    }

    private void accept(TelemetrySeries series, List<TelemetryChartResponse.Point> points) {
        long maxGap = support.maxGapSeconds(points);
        if (maxGap > maxGapSeconds) {
            warnings++;
            message(series, " max sampling gap is " + maxGap + " seconds.");
        }
        maxSamplingGapObserved = Math.max(maxSamplingGapObserved, maxGap);
        acceptedRows += points.size();
        support.increment(mappingStats, "accepted:" + series.metric(), points.size());
        coverageByDeviceMetric.put(series.deviceId() + ":" + series.metric(), (long) points.size());
        MlDatasetNormalizedMetric normalized = support.normalizeMetric(series.metric());
        for (var point : points) {
            extractedRows.add(
                new MlDatasetTelemetryRow(
                    series.deviceId(),
                    series.metric(),
                    normalized.canonicalMetricName(),
                    normalized.rawUnit(),
                    normalized.canonicalUnit(),
                    point.timestamp(),
                    point.value()
                )
            );
        }
    }

    private void message(TelemetrySeries series, String finding) {
        messages.add("Device " + series.deviceId() + " metric " + series.metric() + finding);
    }

    MlDatasetValidationResult result() {
        if (acceptedRows == 0 && rejectedReasons.isEmpty()) {
            support.increment(rejectedReasons, NO_MATCHING_TELEMETRY);
            rejectedRows += minSamples;
            messages.add("No telemetry rows matched the requested dataset filters.");
        }
        return new MlDatasetValidationResult(
            acceptedRows > 0 && rejectedReasons.isEmpty(),
            acceptedRows,
            rejectedRows,
            warnings,
            List.copyOf(messages),
            rejectedReasons,
            mappingStats,
            maintenanceWindowIdsByDevice,
            qualityProfile(),
            extractedRows
                .stream()
                .sorted(
                    Comparator.comparing(MlDatasetTelemetryRow::deviceId)
                        .thenComparing(MlDatasetTelemetryRow::metricName)
                        .thenComparing(MlDatasetTelemetryRow::timestamp)
                )
                .toList()
        );
    }

    private Map<String, Object> qualityProfile() {
        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("rowCount", acceptedRows);
        profile.put("rejectedRows", rejectedRows);
        profile.put("deviceCount", request.deviceIds().stream().distinct().count());
        profile.put("metricCount", request.metrics().stream().distinct().count());
        profile.put(
            "timeRange",
            Map.of("from", request.from().toString(), "to", request.to().toString())
        );
        profile.put("coverageByDeviceMetric", coverageByDeviceMetric);
        profile.put("maxSamplingGapSeconds", maxSamplingGapObserved);
        profile.put(
            "duplicateTimestampRate",
            inspectedPoints == 0 ? 0.0 : (double) duplicateTimestamps / inspectedPoints
        );
        profile.put(
            "nonFiniteImpossibleValueCount",
            rejectedReasons.getOrDefault(NON_FINITE_VALUES, 0L)
        );
        profile.put("unitNormalizationWarnings", 0L);
        profile.put(
            "maintenanceOverlapCount",
            maintenanceWindowIdsByDevice.values().stream().mapToLong(List::size).sum()
        );
        profile.put("labelCoverage", Map.of());
        profile.put("metricSelectionMode", metricSelectionMode.name());
        return profile;
    }
}
