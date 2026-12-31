package com.voltcanary.analytics.service;

import com.voltcanary.analytics.domain.AnalyticsFailure;
import com.voltcanary.analytics.domain.MlDataset;
import com.voltcanary.analytics.domain.MlDatasetStatus;
import com.voltcanary.analytics.domain.MlDatasetVersion;
import com.voltcanary.analytics.domain.MlLifecycleFilter;
import com.voltcanary.analytics.dto.MlDatasetDetailDto;
import com.voltcanary.analytics.dto.MlDatasetSummaryDto;
import com.voltcanary.analytics.repository.MlDatasetLineageRepository;
import com.voltcanary.analytics.repository.MlDatasetRepository;
import com.voltcanary.analytics.repository.MlDatasetVersionRepository;
import com.voltcanary.analytics.repository.MlValidationReportRepository;
import com.voltcanary.common.business.failure.ApplicationFailure;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class MlDatasetQueryService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int FIRST_PAGE_INDEX = 0;
    private static final int MIN_PAGE_SIZE = 1;

    private final MlDatasetRepository datasetRepository;
    private final MlDatasetVersionRepository datasetVersionRepository;
    private final MlValidationReportRepository validationReportRepository;
    private final MlDatasetLineageRepository lineageRepository;
    private final MlDatasetResponseMapper mapper;

    @Transactional(readOnly = true)
    public List<MlDatasetSummaryDto> list(UUID accountId) {
        return list(accountId, MlLifecycleFilter.DEFAULT);
    }

    @Transactional(readOnly = true)
    public List<MlDatasetSummaryDto> list(UUID accountId, MlLifecycleFilter statusFilter) {
        return list(accountId, statusFilter, FIRST_PAGE_INDEX, MAX_PAGE_SIZE);
    }

    @Transactional(readOnly = true)
    public List<MlDatasetSummaryDto> list(
        UUID accountId,
        MlLifecycleFilter statusFilter,
        int page,
        int size
    ) {
        if (page < FIRST_PAGE_INDEX || size < MIN_PAGE_SIZE || size > MAX_PAGE_SIZE) {
            throw new ApplicationFailure(
                AnalyticsFailure.PAGE_INVALID,
                "page must be non-negative and size must be between 1 and 100"
            );
        }
        MlLifecycleFilter filter = MlLifecycleFilter.orDefault(statusFilter);
        boolean latestOnly = filter.latestDatasetsOnly();
        List<MlDatasetStatus> statuses = filter.datasetStatuses();
        var versions = datasetVersionRepository
            .findInventory(accountId, statuses, latestOnly, PageRequest.of(page, size))
            .getContent();
        var datasets = datasetRepository
            .findAllById(versions.stream().map(MlDatasetVersion::getDatasetId).distinct().toList())
            .stream()
            .collect(Collectors.toMap(MlDataset::getId, dataset -> dataset));
        return versions
            .stream()
            .map(version -> {
                MlDataset dataset = datasets.get(version.getDatasetId());
                if (dataset == null || !accountId.equals(dataset.getAccountId())) {
                    throw new IllegalStateException("Dataset inventory changed while reading");
                }
                return mapper.summary(dataset, version);
            })
            .toList();
    }

    @Transactional(readOnly = true)
    public MlDatasetDetailDto detail(UUID accountId, UUID datasetVersionId) {
        MlDatasetVersion version = datasetVersionRepository
            .findById(datasetVersionId)
            .orElseThrow(() ->
                new ApplicationFailure(
                    AnalyticsFailure.DATASET_NOT_FOUND,
                    "ML dataset version not found"
                )
            );
        if (!accountId.equals(version.getAccountId())) {
            throw new ApplicationFailure(
                AnalyticsFailure.DATASET_NOT_FOUND,
                "ML dataset version not found"
            );
        }
        MlDataset dataset = datasetRepository
            .findById(version.getDatasetId())
            .orElseThrow(() ->
                new ApplicationFailure(AnalyticsFailure.DATASET_NOT_FOUND, "ML dataset not found")
            );
        return new MlDatasetDetailDto(
            mapper.summary(dataset, version),
            validationReportRepository
                .findByDatasetVersionIdOrderByCreatedAtDesc(version.getId())
                .stream()
                .map(mapper::validationReport)
                .toList(),
            lineageRepository
                .findByDatasetVersionId(version.getId())
                .stream()
                .map(mapper::lineage)
                .toList()
        );
    }
}
