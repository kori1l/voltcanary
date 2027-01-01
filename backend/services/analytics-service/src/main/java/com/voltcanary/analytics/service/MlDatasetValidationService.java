package com.voltcanary.analytics.service;

import com.voltcanary.analytics.domain.AnalyticsFailure;
import com.voltcanary.analytics.domain.MaintenanceWindowReadModel;
import com.voltcanary.analytics.dto.MlDatasetWorkbenchPreviewRequest;
import com.voltcanary.analytics.dto.MlInternalDatasetRequest;
import com.voltcanary.analytics.repository.MaintenanceWindowReadModelRepository;
import com.voltcanary.analytics.telemetry.TelemetryChartResponse;
import com.voltcanary.analytics.telemetry.TelemetryClient;
import com.voltcanary.analytics.telemetry.TelemetrySeries;
import com.voltcanary.common.business.failure.ApplicationFailure;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class MlDatasetValidationService {

    private final MaintenanceWindowReadModelRepository maintenanceWindowRepository;
    private final TelemetryClient telemetryClient;
    private final MlDatasetSupportService support;

    public void validateCreateRequest(MlInternalDatasetRequest request) {
        if (!request.to().isAfter(request.from())) {
            throw new ApplicationFailure(
                AnalyticsFailure.TIME_WINDOW_INVALID,
                "Dataset time window must end after it starts"
            );
        }
        if (
            request
                .metrics()
                .stream()
                .anyMatch(metric -> metric == null || metric.isBlank())
        ) {
            throw new ApplicationFailure(
                AnalyticsFailure.DATASET_SELECTION_INVALID,
                "Metrics must not be blank"
            );
        }
        if (request.deviceIds().stream().distinct().count() != request.deviceIds().size()) {
            throw new ApplicationFailure(
                AnalyticsFailure.DATASET_SELECTION_INVALID,
                "Device ids must be unique"
            );
        }
    }

    public void validatePreviewRequest(MlDatasetWorkbenchPreviewRequest request) {
        if (!request.to().isAfter(request.from())) {
            throw new ApplicationFailure(
                AnalyticsFailure.TIME_WINDOW_INVALID,
                "Dataset preview time window must end after it starts"
            );
        }
        if (support.normalizedDeviceIds(request.deviceIds()).size() != request.deviceIds().size()) {
            throw new ApplicationFailure(
                AnalyticsFailure.DATASET_SELECTION_INVALID,
                "Device ids must be unique"
            );
        }
    }

    public MlDatasetValidationResult validateTelemetry(MlInternalDatasetRequest request) {
        var check = new TelemetrySelectionCheck(support, request);
        List<UUID> deviceIds = support.normalizedDeviceIds(request.deviceIds());
        Map<UUID, List<MaintenanceWindowReadModel>> windowsByDevice = maintenanceWindowRepository
            .findActiveOverlappingDevices(deviceIds, request.from(), request.to())
            .stream()
            .collect(Collectors.groupingBy(MaintenanceWindowReadModel::getDeviceId));
        Map<TelemetrySeries, TelemetryChartResponse> charts = telemetryClient.readings(
            deviceIds
                .stream()
                .flatMap(device ->
                    request
                        .metrics()
                        .stream()
                        .map(metric -> new TelemetrySeries(device, metric))
                )
                .toList(),
            request.from(),
            request.to()
        );
        for (UUID deviceId : deviceIds) {
            check.maintenance(deviceId, windowsByDevice.getOrDefault(deviceId, List.of()));
            for (String metric : request.metrics()) {
                var series = new TelemetrySeries(deviceId, metric);
                check.series(series, charts.get(series));
            }
        }
        return check.result();
    }
}
