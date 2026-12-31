package com.voltcanary.analytics.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.analytics.domain.AnalyticsFailure;
import com.voltcanary.analytics.domain.MlDataset;
import com.voltcanary.analytics.domain.MlDatasetSourceType;
import com.voltcanary.analytics.domain.MlDatasetStatus;
import com.voltcanary.analytics.domain.MlDatasetVersion;
import com.voltcanary.analytics.domain.MlExternalDeviceMapping;
import com.voltcanary.analytics.domain.MlImportedFile;
import com.voltcanary.analytics.domain.MlImportedMetricRow;
import com.voltcanary.analytics.domain.MlTrainingSplitStrategy;
import com.voltcanary.analytics.domain.MlValidationReport;
import com.voltcanary.analytics.dto.MlCsvSchemaMapping;
import com.voltcanary.analytics.dto.MlExternalImportResponse;
import com.voltcanary.analytics.repository.MlDatasetRepository;
import com.voltcanary.analytics.repository.MlDatasetVersionRepository;
import com.voltcanary.analytics.repository.MlExternalDeviceMappingRepository;
import com.voltcanary.analytics.repository.MlImportedFileRepository;
import com.voltcanary.analytics.repository.MlImportedMetricRowRepository;
import com.voltcanary.analytics.repository.MlValidationReportRepository;
import com.voltcanary.analytics.service.MlExternalImportParser.ImportResult;
import com.voltcanary.common.business.failure.ApplicationFailure;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

/** Builds and stores the dataset, file, rows, version and report of one external import. */
@Component
@RequiredArgsConstructor
public class MlExternalDatasetRecords {

    private static final String DEFAULT_EXTERNAL_SPLIT_CONFIG =
        "{\"train\":0.7,\"validation\":0.15,\"test\":0.15}";

    private final MlDatasetRepository datasetRepository;
    private final MlDatasetVersionRepository datasetVersionRepository;
    private final MlImportedFileRepository importedFileRepository;
    private final MlImportedMetricRowRepository rowRepository;
    private final MlExternalDeviceMappingRepository deviceMappingRepository;
    private final MlValidationReportRepository validationReportRepository;
    private final ObjectMapper objectMapper;

    MlExternalImportResponse save(
        MlDataset dataset,
        MlImportedFile importedFile,
        MlCsvSchemaMapping mapping,
        ImportResult result,
        String source
    ) {
        Instant now = importedFile.getImportedAt();
        datasetRepository.save(dataset);
        importedFileRepository.save(importedFile);
        saveRows(importedFile.getId(), result);
        var version = createExternalDatasetVersion(importedFile, mapping, result);
        var report = createReport(version.getId(), importedFile.getId(), result, now, source);
        return new MlExternalImportResponse(
            dataset.getId(),
            version.getId(),
            importedFile.getId(),
            report.getId(),
            importedFile.getContentHash(),
            report.getAcceptedRows(),
            report.getRejectedRows(),
            report.getWarningCount(),
            result.messages(),
            now
        );
    }

    private void saveRows(UUID importedFileId, ImportResult result) {
        rowRepository.saveAll(result.acceptedRows());
        Map<String, MlExternalDeviceMapping> mappings = new LinkedHashMap<>();
        for (MlImportedMetricRow row : result.acceptedRows()) {
            mappings.computeIfAbsent(row.getExternalDeviceKey(), key -> {
                MlExternalDeviceMapping mapping = new MlExternalDeviceMapping();
                mapping.setId(UUID.randomUUID());
                mapping.setAccountId(row.getAccountId());
                mapping.setImportedFileId(importedFileId);
                mapping.setExternalDeviceKey(key);
                mapping.setMatchedDeviceId(row.getMatchedDeviceId());
                mapping.setVirtualDeviceKey(row.getVirtualDeviceKey());
                mapping.setDeviceType(row.getDeviceType());
                mapping.setCreatedAt(row.getCreatedAt());
                return mapping;
            });
        }
        deviceMappingRepository.saveAll(mappings.values());
    }

    MlDataset dataset(
        UUID accountId,
        UUID userId,
        String datasetName,
        String description,
        MultipartFile file,
        Instant now
    ) {
        MlDataset dataset = new MlDataset();
        dataset.setId(UUID.randomUUID());
        dataset.setAccountId(accountId);
        dataset.setName(
            datasetName == null || datasetName.isBlank()
                ? file.getOriginalFilename()
                : datasetName.trim()
        );
        dataset.setDescription(description);
        dataset.setSourceType(MlDatasetSourceType.EXTERNAL_IMPORT);
        dataset.setCreatedBy(userId);
        dataset.setCreatedAt(now);
        dataset.setUpdatedAt(now);
        return dataset;
    }

    MlImportedFile importedFile(
        UUID accountId,
        UUID userId,
        UUID datasetId,
        MultipartFile file,
        byte[] content,
        String contentHash,
        MlCsvSchemaMapping mapping,
        String defaultContentType,
        Instant now
    ) {
        MlImportedFile importedFile = new MlImportedFile();
        importedFile.setId(UUID.randomUUID());
        importedFile.setAccountId(accountId);
        importedFile.setDatasetId(datasetId);
        importedFile.setOriginalFilename(
            file.getOriginalFilename() == null ? "dataset" : file.getOriginalFilename()
        );
        importedFile.setContentHash(contentHash);
        importedFile.setContentType(
            file.getContentType() == null ? defaultContentType : file.getContentType()
        );
        importedFile.setSizeBytes(content.length);
        importedFile.setMappingVersion(
            mapping.mappingVersion() == null || mapping.mappingVersion().isBlank()
                ? "external-mapping-v1"
                : mapping.mappingVersion()
        );
        importedFile.setMappingJson(writeJson(mapping));
        importedFile.setArtifactUri(null);
        importedFile.setUploadedBy(userId);
        importedFile.setImportedAt(now);
        return importedFile;
    }

    private MlDatasetVersion createExternalDatasetVersion(
        MlImportedFile importedFile,
        MlCsvSchemaMapping mapping,
        ImportResult result
    ) {
        MlDatasetVersion version = new MlDatasetVersion();
        version.setId(UUID.randomUUID());
        version.setDatasetId(importedFile.getDatasetId());
        version.setAccountId(importedFile.getAccountId());
        version.setVersion(1);
        version.setSourceType(MlDatasetSourceType.EXTERNAL_IMPORT);
        version.setStatus(
            result.acceptedRows().isEmpty() ? MlDatasetStatus.FAILED : MlDatasetStatus.VALIDATING
        );
        version.setSplitStrategy(MlTrainingSplitStrategy.TIME_BASED);
        version.setSplitConfigJson(DEFAULT_EXTERNAL_SPLIT_CONFIG);
        version.setFeatureConfigVersion(
            mapping.mappingVersion() == null || mapping.mappingVersion().isBlank()
                ? "external-mapping-v1"
                : mapping.mappingVersion()
        );
        version.setArtifactHash(importedFile.getContentHash());
        version.setCreatedBy(importedFile.getUploadedBy());
        version.setCreatedAt(importedFile.getImportedAt());
        version.setFailureReason(
            result.acceptedRows().isEmpty() ? "External import produced no accepted rows." : null
        );
        datasetVersionRepository.save(version);
        return version;
    }

    private MlValidationReport createReport(
        UUID datasetVersionId,
        UUID importedFileId,
        ImportResult result,
        Instant now,
        String source
    ) {
        MlValidationReport report = new MlValidationReport();
        report.setId(UUID.randomUUID());
        report.setDatasetVersionId(datasetVersionId);
        report.setImportedFileId(importedFileId);
        report.setAcceptedRows(result.acceptedRows().size());
        report.setRejectedRows(result.rejectedRows());
        report.setWarningCount(result.warningCount());
        report.setRejectedReasonsJson(writeJson(result.rejectedReasons()));
        report.setMappingStatsJson(writeJson(result.mappingStats()));
        report.setQualityProfileJson(writeJson(MlImportQuality.qualityProfile(result)));
        report.setSummary(
            result.rejectedRows() == 0
                ? source + " accepted all rows."
                : source + " accepted rows with validation rejects."
        );
        report.setCreatedAt(now);
        validationReportRepository.save(report);
        return report;
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new ApplicationFailure(
                AnalyticsFailure.METADATA_NOT_SERIALIZABLE,
                "Could not serialize ML import metadata"
            );
        }
    }
}
