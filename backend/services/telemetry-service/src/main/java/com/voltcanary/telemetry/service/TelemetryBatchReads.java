package com.voltcanary.telemetry.service;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.telemetry.domain.MetricSeries;
import com.voltcanary.telemetry.domain.TelemetryFailure;
import com.voltcanary.telemetry.dto.DeviceMetricsResponse;
import com.voltcanary.telemetry.dto.TelemetryBatchRequests;
import com.voltcanary.telemetry.dto.TelemetryChartResponse;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Checks a batch read of another service and answers it with one read per kind of data. */
@Service
@RequiredArgsConstructor
public class TelemetryBatchReads {

    public static final int MAX_DEVICES = 100;
    public static final int MAX_SERIES = 50;

    private final TelemetryAccessService access;
    private final TelemetryReadWindow window;
    private final TelemetryQueryService queries;

    public List<DeviceMetricsResponse> metrics(
        String internalServiceToken,
        TelemetryBatchRequests.Metrics request
    ) {
        access.requireInternalService(internalServiceToken);
        requireItems(request.deviceIds(), MAX_DEVICES);
        var devices = request.deviceIds().stream().distinct().toList();
        if (request.from() == null && request.to() == null) {
            return queries.getMetrics(devices, null, null);
        }
        var range = window.resolve(request.from(), request.to());
        return queries.getMetrics(devices, range.from(), range.to());
    }

    /** Every requested series is answered once, without points when nothing is stored. */
    public List<TelemetryChartResponse> readings(
        String internalServiceToken,
        TelemetryBatchRequests.Readings request
    ) {
        access.requireInternalService(internalServiceToken);
        requireItems(request.series(), MAX_SERIES);
        var series = request
            .series()
            .stream()
            .map(item -> new MetricSeries(item.deviceId(), item.metric()))
            .distinct()
            .toList();
        if (
            series
                .stream()
                .anyMatch(
                    item ->
                        item.deviceId() == null || item.metric() == null || item.metric().isBlank()
                )
        ) {
            throw invalid("Every series needs a device and a metric");
        }
        var range = window.resolve(request.from(), request.to());
        return queries.charts(series, range.from(), range.to());
    }

    private static void requireItems(List<?> items, int limit) {
        if (
            items == null ||
            items.isEmpty() ||
            items.size() > limit ||
            items.stream().anyMatch(Objects::isNull)
        ) {
            throw invalid("A batch read needs 1 to " + limit + " items");
        }
    }

    private static ApplicationFailure invalid(String explanation) {
        return new ApplicationFailure(TelemetryFailure.BATCH_READ_INVALID, explanation);
    }
}
