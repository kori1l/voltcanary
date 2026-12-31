package com.voltcanary.analytics.service;

import com.voltcanary.analytics.domain.AnalyticsFailure;
import com.voltcanary.analytics.domain.MaintenanceOutcomeReadModel;
import com.voltcanary.analytics.domain.MaintenanceWindowReadModel;
import com.voltcanary.analytics.domain.MlCanonicalMetricRow;
import com.voltcanary.analytics.domain.MlDatasetVersion;
import com.voltcanary.analytics.domain.MlHorizonLabelGenerationJob;
import com.voltcanary.analytics.domain.MlLabel;
import com.voltcanary.analytics.domain.MlLabelType;
import com.voltcanary.analytics.dto.MlHorizonLabelGenerationResult;
import com.voltcanary.analytics.repository.MaintenanceOutcomeReadModelRepository;
import com.voltcanary.analytics.repository.MaintenanceWindowReadModelRepository;
import com.voltcanary.analytics.repository.MlCanonicalMetricRowRepository;
import com.voltcanary.analytics.repository.MlLabelRepository;
import com.voltcanary.analytics.service.MlHorizonLabelPolicy.PlannedLabel;
import com.voltcanary.common.business.failure.ApplicationFailure;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public final class MlHorizonLabelMaterialization {

    private final MlCanonicalMetricRowRepository canonicalMetricRowRepository;
    private final MaintenanceOutcomeReadModelRepository outcomeRepository;
    private final MaintenanceWindowReadModelRepository maintenanceWindowRepository;
    private final MlLabelRepository labelRepository;
    private final MlHorizonLabelPolicy labelPolicy;
    private final Clock clock;

    MlHorizonLabelGenerationResult generateLabels(
        MlHorizonLabelGenerationJob job,
        MlDatasetVersion datasetVersion
    ) {
        List<MlCanonicalMetricRow> rows =
            canonicalMetricRowRepository.findByDatasetVersionIdOrderByTimestampAsc(
                datasetVersion.getId()
            );
        if (rows.isEmpty()) {
            throw new ApplicationFailure(
                AnalyticsFailure.DATASET_EMPTY,
                "Dataset version has no canonical rows"
            );
        }
        List<PlannedLabel> planned = plan(job, rows);
        String lineageHash = labelPolicy.lineageHash(
            datasetVersion.getId(),
            job.getGenerationVersion(),
            job.getHorizonDays(),
            planned
        );

        labelRepository.deleteGeneratedOutcomeLabels(
            job.getAccountId(),
            datasetVersion.getId(),
            job.getHorizonDays()
        );
        Instant now = clock.instant();
        List<MlLabel> labels = planned
            .stream()
            .map(item ->
                labelPolicy.toLabel(
                    job.getAccountId(),
                    job.getSubmittedBy(),
                    datasetVersion.getId(),
                    job.getGenerationVersion(),
                    lineageHash,
                    now,
                    item
                )
            )
            .toList();
        labelRepository.saveAll(labels);

        return new MlHorizonLabelGenerationResult(
            lineageHash,
            labels.size(),
            (int) labels
                .stream()
                .filter(label -> labelPolicy.isPositive(label.getLabel()))
                .count(),
            count(labels, MlLabelType.NORMAL),
            count(labels, MlLabelType.MAINTENANCE),
            count(labels, MlLabelType.UNRESOLVED_ANOMALY),
            rows.size() - labels.size()
        );
    }

    /** The label of every row whose horizon is decided by the outcomes known so far. */
    private List<PlannedLabel> plan(
        MlHorizonLabelGenerationJob job,
        List<MlCanonicalMetricRow> rows
    ) {
        Instant first = rows.getFirst().getTimestamp();
        Instant observedThrough = rows
            .stream()
            .map(MlCanonicalMetricRow::getTimestamp)
            .max(Comparator.naturalOrder())
            .orElse(first);
        Map<UUID, Instant> observedThroughByDevice = rows
            .stream()
            .filter(row -> row.getDeviceId() != null)
            .collect(
                Collectors.toMap(
                    MlCanonicalMetricRow::getDeviceId,
                    MlCanonicalMetricRow::getTimestamp,
                    (left, right) -> left.isAfter(right) ? left : right
                )
            );
        Instant horizonEnd = observedThrough.plus(job.getHorizonDays(), ChronoUnit.DAYS);
        Map<UUID, List<MaintenanceOutcomeReadModel>> outcomesByDevice = outcomeRepository
            .findByAccountAndObservedRange(job.getAccountId(), first, horizonEnd)
            .stream()
            .filter(outcome -> outcome.getDeviceId() != null)
            .collect(Collectors.groupingBy(MaintenanceOutcomeReadModel::getDeviceId));

        Map<UUID, List<MaintenanceWindowReadModel>> windowsByDevice = maintenanceWindowRepository
            .findActiveOverlappingDevices(
                observedThroughByDevice.keySet(),
                first,
                observedThrough.plusMillis(1)
            )
            .stream()
            .collect(Collectors.groupingBy(MaintenanceWindowReadModel::getDeviceId));

        return rows
            .stream()
            .map(row ->
                labelPolicy.labelFor(
                    row,
                    outcomesByDevice.getOrDefault(row.getDeviceId(), List.of()),
                    windowsByDevice.getOrDefault(row.getDeviceId(), List.of()),
                    observedThroughByDevice.get(row.getDeviceId()),
                    job
                )
            )
            .filter(Objects::nonNull)
            .toList();
    }

    private static int count(List<MlLabel> labels, MlLabelType type) {
        return (int) labels
            .stream()
            .filter(label -> label.getLabel() == type)
            .count();
    }
}
