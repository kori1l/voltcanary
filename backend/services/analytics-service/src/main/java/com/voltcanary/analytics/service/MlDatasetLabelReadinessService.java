package com.voltcanary.analytics.service;

import com.voltcanary.analytics.domain.MaintenanceOutcomeReadModel;
import com.voltcanary.analytics.domain.MaintenanceWindowReadModel;
import com.voltcanary.analytics.domain.MlLabelType;
import com.voltcanary.analytics.domain.MlModelFamily;
import com.voltcanary.analytics.dto.MlDatasetLabelReadinessDto;
import com.voltcanary.analytics.dto.MlWorkbenchStatus;
import com.voltcanary.analytics.repository.MaintenanceOutcomeReadModelRepository;
import com.voltcanary.analytics.repository.MaintenanceWindowReadModelRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class MlDatasetLabelReadinessService {

    private static final double MIN_LABEL_COVERAGE = 0.8;
    private static final Set<MlLabelType> UNRESOLVED_LABELS = EnumSet.of(
        MlLabelType.UNRESOLVED_ANOMALY,
        MlLabelType.SENSOR_FAULT,
        MlLabelType.UNKNOWN
    );

    private final MaintenanceOutcomeReadModelRepository maintenanceOutcomeRepository;
    private final MaintenanceWindowReadModelRepository maintenanceWindowRepository;
    private final MlDatasetSupportService support;

    public MlDatasetLabelReadinessDto labelReadiness(
        UUID accountId,
        MlModelFamily modelFamily,
        Integer horizonDays,
        Instant from,
        Instant to,
        MlDatasetValidationResult validation
    ) {
        if (modelFamily != MlModelFamily.FAILURE_PREDICTION) {
            return null;
        }
        List<MlDatasetTelemetryRow> rows = validation.extractedRows();
        if (horizonDays == null || horizonDays < 1) {
            return withoutLabels(horizonDays, rows.size());
        }
        if (rows.isEmpty()) {
            return withoutLabels(horizonDays, 0);
        }
        Map<UUID, Instant> observedThroughByDevice = new LinkedHashMap<>();
        for (MlDatasetTelemetryRow row : rows) {
            observedThroughByDevice.merge(row.deviceId(), row.timestamp(), (left, right) ->
                left.isAfter(right) ? left : right
            );
        }
        Instant horizonEnd = to.plus(Duration.ofDays(horizonDays));
        Map<UUID, List<MaintenanceOutcomeReadModel>> outcomesByDevice = new LinkedHashMap<>();
        for (MaintenanceOutcomeReadModel outcome : maintenanceOutcomeRepository.findByAccountAndObservedRange(
            accountId,
            from,
            horizonEnd
        )) {
            outcomesByDevice
                .computeIfAbsent(outcome.getDeviceId(), ignored -> new ArrayList<>())
                .add(outcome);
        }
        Map<UUID, List<MaintenanceWindowReadModel>> windowsByDevice = maintenanceWindowRepository
            .findActiveOverlappingDevices(observedThroughByDevice.keySet(), from, to)
            .stream()
            .collect(Collectors.groupingBy(MaintenanceWindowReadModel::getDeviceId));

        var counts = new EnumMap<LabelObservation, Long>(LabelObservation.class);
        for (MlDatasetTelemetryRow row : rows) {
            var observation = support.isMlExcluded(
                row,
                windowsByDevice.getOrDefault(row.deviceId(), List.of())
            )
                ? LabelObservation.MAINTENANCE_EXCLUDED
                : observe(
                      row,
                      row.timestamp().plus(Duration.ofDays(horizonDays)),
                      outcomesByDevice.getOrDefault(row.deviceId(), List.of()),
                      observedThroughByDevice.get(row.deviceId())
                  );
            counts.merge(observation, 1L, Long::sum);
        }
        return readiness(horizonDays, rows.size(), counts);
    }

    /** What the horizon after one telemetry row says about its label. */
    private enum LabelObservation {
        MAINTENANCE_EXCLUDED,
        POSITIVE,
        UNRESOLVED,
        UNOBSERVABLE,
        NORMAL,
    }

    private LabelObservation observe(
        MlDatasetTelemetryRow row,
        Instant horizonEnd,
        List<MaintenanceOutcomeReadModel> outcomes,
        Instant observedThrough
    ) {
        var labels = outcomes
            .stream()
            .filter(
                outcome ->
                    outcome.getObservedAt().isAfter(row.timestamp()) &&
                    !outcome.getObservedAt().isAfter(horizonEnd)
            )
            .map(support::labelType)
            .toList();
        if (labels.stream().anyMatch(support::isPositive)) {
            return LabelObservation.POSITIVE;
        }
        if (labels.stream().anyMatch(UNRESOLVED_LABELS::contains)) {
            return LabelObservation.UNRESOLVED;
        }
        return observedThrough == null || horizonEnd.isAfter(observedThrough)
            ? LabelObservation.UNOBSERVABLE
            : LabelObservation.NORMAL;
    }

    private static MlDatasetLabelReadinessDto withoutLabels(
        Integer horizonDays,
        long unobservable
    ) {
        return new MlDatasetLabelReadinessDto(
            horizonDays,
            0,
            0,
            0,
            unobservable,
            0,
            0.0,
            MlWorkbenchStatus.BLOCKED
        );
    }

    private static MlDatasetLabelReadinessDto readiness(
        int horizonDays,
        int rows,
        Map<LabelObservation, Long> counts
    ) {
        long positive = counts.getOrDefault(LabelObservation.POSITIVE, 0L);
        long normal = counts.getOrDefault(LabelObservation.NORMAL, 0L);
        long unresolved = counts.getOrDefault(LabelObservation.UNRESOLVED, 0L);
        long excluded = counts.getOrDefault(LabelObservation.MAINTENANCE_EXCLUDED, 0L);
        double coverageRatio = (double) (positive + normal + unresolved + excluded) / rows;
        return new MlDatasetLabelReadinessDto(
            horizonDays,
            positive,
            normal,
            unresolved,
            counts.getOrDefault(LabelObservation.UNOBSERVABLE, 0L),
            excluded,
            coverageRatio,
            status(positive, normal, coverageRatio)
        );
    }

    private static MlWorkbenchStatus status(long positive, long normal, double coverageRatio) {
        if (positive == 0) {
            return MlWorkbenchStatus.BLOCKED;
        }
        return coverageRatio < MIN_LABEL_COVERAGE || normal == 0
            ? MlWorkbenchStatus.READY_WITH_WARNINGS
            : MlWorkbenchStatus.READY;
    }
}
