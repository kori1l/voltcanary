package com.voltcanary.analytics.service;

import com.voltcanary.analytics.domain.MlCanonicalMetricRow;
import com.voltcanary.analytics.domain.MlDataset;
import com.voltcanary.analytics.domain.MlDatasetLineage;
import com.voltcanary.analytics.domain.MlDatasetSourceType;
import com.voltcanary.analytics.domain.MlDatasetStatus;
import com.voltcanary.analytics.domain.MlDatasetVersion;
import com.voltcanary.analytics.domain.MlValidationReport;
import com.voltcanary.analytics.dto.MlInternalDatasetRequest;
import com.voltcanary.analytics.dto.MlInternalDatasetResponse;
import com.voltcanary.analytics.repository.MlCanonicalMetricRowRepository;
import com.voltcanary.analytics.repository.MlDatasetLineageRepository;
import com.voltcanary.analytics.repository.MlDatasetRepository;
import com.voltcanary.analytics.repository.MlDatasetVersionRepository;
import com.voltcanary.analytics.repository.MlValidationReportRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** Stores one dataset version selected from internal telemetry with its rows, report and lineage. */
@Component
@Slf4j
@RequiredArgsConstructor
public class MlInternalDatasetRecords {

    private static final int LINEAGE_ROW_PREVIEW_LIMIT = 10;

    private final MlDatasetRepository datasetRepository;
    private final MlDatasetVersionRepository datasetVersionRepository;
    private final MlValidationReportRepository validationReportRepository;
    private final MlDatasetLineageRepository lineageRepository;
    private final MlCanonicalMetricRowRepository canonicalMetricRowRepository;
    private final MlDatasetSupportService support;
    private final Clock clock;

    MlInternalDatasetResponse save(
        UUID accountId,
        UUID userId,
        MlInternalDatasetRequest request,
        MlDatasetValidationResult validation,
        Map<String, Object> qualityProfile
    ) {
        Instant now = clock.instant();
        MlDataset dataset = dataset(accountId, userId, request, now);
        datasetRepository.save(dataset);
        MlDatasetVersion version = version(dataset, request, validation);
        datasetVersionRepository.save(version);
        if (validation.ready()) {
            canonicalMetricRowRepository.saveAll(
                canonicalRows(accountId, version.getId(), request, validation.extractedRows(), now)
            );
            version.setStatus(MlDatasetStatus.READY);
            version.setReadyAt(now);
            version.setImmutableRowReference(immutableRowReference(version.getId()));
            version.setDataHash(dataHash(validation.extractedRows()));
            datasetVersionRepository.save(version);
        }

        MlValidationReport report = report(version, validation, qualityProfile);
        validationReportRepository.save(report);
        lineageRepository.save(lineage(version, request, validation));
        log.info(
            "mlDatasetCreated datasetId={} datasetVersionId={} accountId={} sourceType={} status={} acceptedRows={} rejectedRows={} warningCount={}",
            dataset.getId(),
            version.getId(),
            accountId,
            version.getSourceType(),
            version.getStatus(),
            report.getAcceptedRows(),
            report.getRejectedRows(),
            report.getWarningCount()
        );

        return new MlInternalDatasetResponse(
            dataset.getId(),
            version.getId(),
            accountId,
            version.getVersion(),
            version.getStatus(),
            version.getSplitStrategy(),
            report.getAcceptedRows(),
            report.getRejectedRows(),
            report.getWarningCount(),
            validation.messages(),
            version.getCreatedAt(),
            version.getReadyAt()
        );
    }

    private static MlDataset dataset(
        UUID accountId,
        UUID userId,
        MlInternalDatasetRequest request,
        Instant now
    ) {
        MlDataset dataset = new MlDataset();
        dataset.setId(UUID.randomUUID());
        dataset.setAccountId(accountId);
        dataset.setName(request.name().trim());
        dataset.setDescription(request.description());
        dataset.setSourceType(MlDatasetSourceType.INTERNAL_TELEMETRY);
        dataset.setCreatedBy(userId);
        dataset.setCreatedAt(now);
        dataset.setUpdatedAt(now);
        return dataset;
    }

    private MlDatasetVersion version(
        MlDataset dataset,
        MlInternalDatasetRequest request,
        MlDatasetValidationResult validation
    ) {
        MlDatasetVersion version = new MlDatasetVersion();
        version.setId(UUID.randomUUID());
        version.setDatasetId(dataset.getId());
        version.setAccountId(dataset.getAccountId());
        version.setVersion(1);
        version.setSourceType(MlDatasetSourceType.INTERNAL_TELEMETRY);
        version.setStatus(validation.ready() ? MlDatasetStatus.VALIDATING : MlDatasetStatus.FAILED);
        version.setSplitStrategy(support.normalizedSplitStrategy(request.splitStrategy()));
        version.setSplitConfigJson(
            support.blankToDefault(
                request.splitConfigJson(),
                MlDatasetSupportService.DEFAULT_SPLIT_CONFIG
            )
        );
        version.setFeatureConfigVersion(
            support.blankToDefault(request.featureConfigVersion(), "feature-config-v1")
        );
        version.setSourceWindowStart(request.from());
        version.setSourceWindowEnd(request.to());
        version.setCreatedBy(dataset.getCreatedBy());
        version.setCreatedAt(dataset.getCreatedAt());
        version.setReadyAt(null);
        version.setFailureReason(
            validation.ready() ? null : String.join("; ", validation.messages())
        );
        return version;
    }

    private MlValidationReport report(
        MlDatasetVersion version,
        MlDatasetValidationResult validation,
        Map<String, Object> qualityProfile
    ) {
        MlValidationReport report = new MlValidationReport();
        report.setId(UUID.randomUUID());
        report.setDatasetVersionId(version.getId());
        report.setAcceptedRows(validation.acceptedRows());
        report.setRejectedRows(validation.rejectedRows());
        report.setWarningCount(validation.warningCount());
        report.setRejectedReasonsJson(support.writeJson(validation.rejectedReasons()));
        report.setMappingStatsJson(support.writeJson(validation.mappingStats()));
        report.setQualityProfileJson(support.writeJson(qualityProfile));
        report.setSummary(
            validation.ready()
                ? "Telemetry selection is ready for training."
                : "Telemetry selection failed validation."
        );
        report.setCreatedAt(version.getCreatedAt());
        return report;
    }

    private MlDatasetLineage lineage(
        MlDatasetVersion version,
        MlInternalDatasetRequest request,
        MlDatasetValidationResult validation
    ) {
        MlDatasetLineage lineage = new MlDatasetLineage();
        lineage.setId(UUID.randomUUID());
        lineage.setDatasetVersionId(version.getId());
        lineage.setSourceType(MlDatasetSourceType.INTERNAL_TELEMETRY);
        lineage.setSourceReference("telemetry-service:/telemetry/devices/{deviceId}/readings");
        lineage.setFilterJson(support.writeJson(lineageFilter(request, validation)));
        lineage.setSelectedDevicesJson(support.writeJson(request.deviceIds()));
        lineage.setSelectedMetricsJson(support.writeJson(request.metrics()));
        lineage.setSourceWindowStart(request.from());
        lineage.setSourceWindowEnd(request.to());
        lineage.setContentHash(
            support.sha256(
                lineage.getFilterJson() +
                    lineage.getSelectedDevicesJson() +
                    lineage.getSelectedMetricsJson()
            )
        );
        lineage.setCreatedAt(version.getCreatedAt());
        return lineage;
    }

    private Map<String, Object> lineageFilter(
        MlInternalDatasetRequest request,
        MlDatasetValidationResult validation
    ) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("from", request.from().toString());
        value.put("to", request.to().toString());
        value.put("deviceType", request.deviceType());
        value.put(
            "deviceMetadata",
            request.deviceMetadata() == null ? Map.of() : request.deviceMetadata()
        );
        value.put("maintenanceWindowIdsByDevice", validation.maintenanceWindowIdsByDevice());
        value.put(
            "minSamplesPerMetric",
            support.minSamplesPerMetric(request.minSamplesPerMetric())
        );
        value.put(
            "maxSamplingGapSeconds",
            support.maxSamplingGapSeconds(request.maxSamplingGapSeconds())
        );
        value.put("previewId", request.previewId());
        value.put("previewHash", request.previewHash());
        value.put("modelFamily", support.normalizedModelFamily(request.modelFamily()).name());
        value.put("horizonDays", request.horizonDays());
        value.put(
            "metricSelectionMode",
            support.normalizedMetricSelectionMode(request.metricSelectionMode()).name()
        );
        value.put("validationMessages", validation.messages());
        value.put("materializedRowCount", validation.extractedRows().size());
        value.put(
            "materializedRowPreview",
            validation
                .extractedRows()
                .stream()
                .limit(LINEAGE_ROW_PREVIEW_LIMIT)
                .map(row ->
                    Map.of(
                        "deviceId",
                        row.deviceId().toString(),
                        "metricName",
                        row.metricName(),
                        "canonicalMetricName",
                        row.canonicalMetricName(),
                        "rawUnit",
                        row.rawUnit() == null ? "" : row.rawUnit(),
                        "canonicalUnit",
                        row.canonicalUnit() == null ? "" : row.canonicalUnit(),
                        "timestamp",
                        row.timestamp().toString()
                    )
                )
                .toList()
        );
        return value;
    }

    private List<MlCanonicalMetricRow> canonicalRows(
        UUID accountId,
        UUID datasetVersionId,
        MlInternalDatasetRequest request,
        List<MlDatasetTelemetryRow> rows,
        Instant now
    ) {
        return rows
            .stream()
            .map(row -> {
                MlCanonicalMetricRow canonical = new MlCanonicalMetricRow();
                canonical.setId(UUID.randomUUID());
                canonical.setAccountId(accountId);
                canonical.setDatasetVersionId(datasetVersionId);
                canonical.setSourceType(MlDatasetSourceType.INTERNAL_TELEMETRY);
                canonical.setDeviceId(row.deviceId());
                canonical.setExternalDeviceKey(null);
                canonical.setVirtualDeviceKey("internal:" + accountId + ":" + row.deviceId());
                canonical.setDeviceType(request.deviceType());
                canonical.setSourceId("telemetry-service");
                canonical.setSensorId(row.metricName());
                canonical.setTimestamp(row.timestamp());
                canonical.setMetricName(row.metricName());
                canonical.setCanonicalMetricName(row.canonicalMetricName());
                canonical.setNumericValue(row.numericValue());
                canonical.setRawUnit(row.rawUnit());
                canonical.setCanonicalUnit(row.canonicalUnit());
                canonical.setQualityFlags("[]");
                canonical.setMetadataJson(
                    support.writeJson(
                        request.deviceMetadata() == null ? Map.of() : request.deviceMetadata()
                    )
                );
                canonical.setSourceLineage(
                    support.writeJson(
                        Map.of(
                            "source",
                            "internal_telemetry",
                            "deviceId",
                            row.deviceId().toString(),
                            "metricName",
                            row.metricName(),
                            "timestamp",
                            row.timestamp().toString()
                        )
                    )
                );
                canonical.setCreatedAt(now);
                return canonical;
            })
            .toList();
    }

    private String immutableRowReference(UUID datasetVersionId) {
        return "ml_canonical_metric_rows:dataset_version_id=" + datasetVersionId;
    }

    private String dataHash(List<MlDatasetTelemetryRow> rows) {
        StringBuilder builder = new StringBuilder();
        for (MlDatasetTelemetryRow row : rows) {
            builder
                .append(row.deviceId())
                .append('|')
                .append(row.metricName())
                .append('|')
                .append(row.canonicalMetricName())
                .append('|')
                .append(row.rawUnit() == null ? "" : row.rawUnit())
                .append('|')
                .append(row.canonicalUnit() == null ? "" : row.canonicalUnit())
                .append('|')
                .append(row.timestamp())
                .append('|')
                .append(Double.toString(row.numericValue()))
                .append('\n');
        }
        return support.sha256(builder.toString());
    }
}
