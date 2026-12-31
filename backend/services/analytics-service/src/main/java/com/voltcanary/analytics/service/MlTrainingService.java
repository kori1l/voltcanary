package com.voltcanary.analytics.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.analytics.domain.AnalyticsFailure;
import com.voltcanary.analytics.domain.MlDatasetStatus;
import com.voltcanary.analytics.domain.MlDatasetVersion;
import com.voltcanary.analytics.domain.MlFeatureSnapshot;
import com.voltcanary.analytics.domain.MlFeatureSnapshotStatus;
import com.voltcanary.analytics.domain.MlLifecycleAction;
import com.voltcanary.analytics.domain.MlLifecycleFilter;
import com.voltcanary.analytics.domain.MlModelFamily;
import com.voltcanary.analytics.domain.MlTrainingRun;
import com.voltcanary.analytics.domain.MlTrainingRunStatus;
import com.voltcanary.analytics.dto.MlLifecycleActionRequest;
import com.voltcanary.analytics.dto.MlLifecycleImpactResponse;
import com.voltcanary.analytics.dto.MlTrainingRunDto;
import com.voltcanary.analytics.dto.MlTrainingRunRequest;
import com.voltcanary.analytics.repository.ManagedRows;
import com.voltcanary.analytics.repository.MlDatasetVersionRepository;
import com.voltcanary.analytics.repository.MlFeatureSnapshotRepository;
import com.voltcanary.analytics.repository.MlModelVersionRepository;
import com.voltcanary.analytics.repository.MlTrainingRunRepository;
import com.voltcanary.common.business.failure.ApplicationFailure;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class MlTrainingService {

    private static final int DEFAULT_PAGE_SIZE = 100;
    private static final int MAX_PAGE_SIZE = 200;
    private static final int MIN_PAGE_SIZE = 1;
    private static final int FIRST_PAGE_INDEX = 0;

    private static final String DEFAULT_ANOMALY_ALGORITHM = "sklearn-isolation-forest-v1";
    private static final String DEFAULT_FAILURE_ALGORITHM =
        "sklearn-logistic-regression-failure-v1";

    private final MlDatasetVersionRepository datasetVersionRepository;
    private final MlFeatureSnapshotRepository featureSnapshotRepository;
    private final MlTrainingRunRepository trainingRunRepository;
    private final ManagedRows rows;
    private final MlModelVersionRepository modelVersionRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Transactional
    public MlTrainingRunDto create(UUID accountId, UUID userId, MlTrainingRunRequest request) {
        MlDatasetVersion datasetVersion = datasetVersionRepository
            .findById(request.datasetVersionId())
            .orElseThrow(() ->
                new ApplicationFailure(
                    AnalyticsFailure.DATASET_NOT_FOUND,
                    "ML dataset version not found"
                )
            );
        if (!accountId.equals(datasetVersion.getAccountId())) {
            throw new ApplicationFailure(
                AnalyticsFailure.DATASET_NOT_FOUND,
                "ML dataset version not found"
            );
        }
        if (datasetVersion.getStatus() != MlDatasetStatus.READY) {
            throw new ApplicationFailure(
                AnalyticsFailure.DATASET_NOT_READY,
                "ML dataset version must be READY"
            );
        }
        MlFeatureSnapshot featureSnapshot = featureSnapshotRepository
            .findById(request.featureSnapshotId())
            .orElseThrow(() ->
                new ApplicationFailure(
                    AnalyticsFailure.FEATURE_SNAPSHOT_NOT_FOUND,
                    "ML feature snapshot not found"
                )
            );
        if (!datasetVersion.getId().equals(featureSnapshot.getDatasetVersionId())) {
            throw new ApplicationFailure(
                AnalyticsFailure.TRAINING_REQUEST_INVALID,
                "Feature snapshot must belong to the dataset version"
            );
        }
        if (featureSnapshot.getLifecycleStatus() != MlFeatureSnapshotStatus.ACTIVE) {
            throw new ApplicationFailure(
                AnalyticsFailure.TRAINING_REQUEST_INVALID,
                "Feature snapshot must be active"
            );
        }
        validateTrainingRequest(request, featureSnapshot);

        Instant now = clock.instant();
        MlTrainingRun run = new MlTrainingRun();
        run.setId(UUID.randomUUID());
        run.setAccountId(accountId);
        run.setDatasetVersionId(datasetVersion.getId());
        run.setFeatureSnapshotId(featureSnapshot.getId());
        run.setModelFamily(request.modelFamily());
        run.setAlgorithm(resolveAlgorithm(request));
        run.setHyperparametersJson(trainingHyperparameters(request));
        run.setStatus(MlTrainingRunStatus.QUEUED);
        run.setCreatedBy(userId);
        run.setCreatedAt(now);
        trainingRunRepository.save(run);
        return response(run);
    }

    private void validateTrainingRequest(
        MlTrainingRunRequest request,
        MlFeatureSnapshot featureSnapshot
    ) {
        if (
            request.modelFamily() != MlModelFamily.ANOMALY_DETECTION &&
            request.modelFamily() != MlModelFamily.FAILURE_PREDICTION
        ) {
            throw new ApplicationFailure(
                AnalyticsFailure.TRAINING_REQUEST_INVALID,
                "Only ANOMALY_DETECTION and FAILURE_PREDICTION training are implemented"
            );
        }
        if (request.modelFamily() != MlModelFamily.FAILURE_PREDICTION) {
            return;
        }
        if (request.failureHorizonDays() == null || request.failureHorizonDays() < 1) {
            throw new ApplicationFailure(
                AnalyticsFailure.TRAINING_REQUEST_INVALID,
                "FAILURE_PREDICTION training requires failureHorizonDays"
            );
        }
        if (!MlModelFamily.FAILURE_PREDICTION.name().equals(featureSnapshot.getModelFamily())) {
            throw new ApplicationFailure(
                AnalyticsFailure.TRAINING_REQUEST_INVALID,
                "Failure prediction training requires a FAILURE_PREDICTION feature snapshot"
            );
        }
        if (!request.failureHorizonDays().equals(featureSnapshot.getHorizonDays())) {
            throw new ApplicationFailure(
                AnalyticsFailure.TRAINING_REQUEST_INVALID,
                "Failure prediction training horizon must match the feature snapshot horizon"
            );
        }
    }

    private String resolveAlgorithm(MlTrainingRunRequest request) {
        if (request.algorithm() != null && !request.algorithm().isBlank()) {
            return request.algorithm();
        }
        return request.modelFamily() == MlModelFamily.FAILURE_PREDICTION
            ? DEFAULT_FAILURE_ALGORITHM
            : DEFAULT_ANOMALY_ALGORITHM;
    }

    @Transactional(readOnly = true)
    public List<MlTrainingRunDto> list(UUID accountId) {
        return list(accountId, MlLifecycleFilter.DEFAULT);
    }

    @Transactional(readOnly = true)
    public List<MlTrainingRunDto> list(UUID accountId, MlLifecycleFilter statusFilter) {
        return list(accountId, statusFilter, FIRST_PAGE_INDEX, DEFAULT_PAGE_SIZE);
    }

    @Transactional(readOnly = true)
    public List<MlTrainingRunDto> list(
        UUID accountId,
        MlLifecycleFilter statusFilter,
        int page,
        int size
    ) {
        MlLifecycleFilter filter = MlLifecycleFilter.orDefault(statusFilter);
        if (page < FIRST_PAGE_INDEX || size < MIN_PAGE_SIZE || size > MAX_PAGE_SIZE) {
            throw new ApplicationFailure(
                AnalyticsFailure.PAGE_INVALID,
                "page must be nonnegative and size must be between 1 and 200"
            );
        }
        var pagination = org.springframework.data.domain.PageRequest.of(
            page,
            size,
            org.springframework.data.domain.Sort.by(
                org.springframework.data.domain.Sort.Direction.DESC,
                "createdAt",
                "id"
            )
        );
        return trainingRunRepository
            .findByAccountIdAndStatusIn(accountId, filter.trainingStatuses(), pagination)
            .stream()
            .map(this::response)
            .toList();
    }

    @Transactional(readOnly = true)
    public MlTrainingRunDto get(UUID accountId, UUID runId) {
        return response(findOwned(accountId, runId));
    }

    @Transactional
    public MlTrainingRunDto cancel(UUID accountId, UUID runId) {
        MlTrainingRun run = trainingRunRepository
            .lockById(runId)
            .orElseThrow(() ->
                new ApplicationFailure(
                    AnalyticsFailure.TRAINING_RUN_NOT_FOUND,
                    "ML training run not found"
                )
            );
        rows.reload(run);
        if (!accountId.equals(run.getAccountId())) throw new ApplicationFailure(
            AnalyticsFailure.TRAINING_RUN_NOT_FOUND,
            "ML training run not found"
        );
        if (
            run.getStatus() != MlTrainingRunStatus.QUEUED &&
            run.getStatus() != MlTrainingRunStatus.RUNNING
        ) {
            throw new ApplicationFailure(
                AnalyticsFailure.TRAINING_STATE_INVALID,
                "Only queued or running training runs can be canceled"
            );
        }
        if (run.getStatus() == MlTrainingRunStatus.RUNNING) {
            run.setCancellationRequested(true);
            run.setLogsSummary("Training run cancellation requested by operator.");
        } else {
            run.setStatus(MlTrainingRunStatus.CANCELED);
            run.setCompletedAt(clock.instant());
            run.setLogsSummary("Training run canceled by operator.");
        }
        trainingRunRepository.save(run);
        return response(run);
    }

    @Transactional
    public MlTrainingRunDto retry(UUID accountId, UUID runId) {
        MlTrainingRun failed = findOwned(accountId, runId);
        if (
            failed.getStatus() != MlTrainingRunStatus.FAILED &&
            failed.getStatus() != MlTrainingRunStatus.CANCELED
        ) {
            throw new ApplicationFailure(
                AnalyticsFailure.TRAINING_STATE_INVALID,
                "Only failed or canceled training runs can be retried"
            );
        }
        MlTrainingRun retry = new MlTrainingRun();
        retry.setId(UUID.randomUUID());
        retry.setAccountId(failed.getAccountId());
        retry.setDatasetVersionId(failed.getDatasetVersionId());
        retry.setFeatureSnapshotId(failed.getFeatureSnapshotId());
        retry.setModelFamily(failed.getModelFamily());
        retry.setAlgorithm(failed.getAlgorithm());
        retry.setHyperparametersJson(failed.getHyperparametersJson());
        retry.setStatus(MlTrainingRunStatus.QUEUED);
        retry.setRetryCount(failed.getRetryCount() + 1);
        retry.setCreatedBy(failed.getCreatedBy());
        retry.setCreatedAt(clock.instant());
        trainingRunRepository.save(retry);
        return response(retry);
    }

    @Transactional
    public MlTrainingRunDto archive(
        UUID accountId,
        UUID actorId,
        UUID runId,
        MlLifecycleActionRequest request
    ) {
        MlTrainingRun run = findOwned(accountId, runId);
        String reason = requiredReason(request);
        if (run.getStatus() == MlTrainingRunStatus.DELETED) {
            throw new ApplicationFailure(
                AnalyticsFailure.TRAINING_RUN_NOT_FOUND,
                "ML training run not found"
            );
        }
        if (
            run.getStatus() == MlTrainingRunStatus.QUEUED ||
            run.getStatus() == MlTrainingRunStatus.RUNNING
        ) {
            throw new ApplicationFailure(
                AnalyticsFailure.TRAINING_STATE_INVALID,
                "Queued or running training runs must be canceled before archive"
            );
        }
        run.setStatus(MlTrainingRunStatus.ARCHIVED);
        stampLifecycle(run, actorId, reason);
        trainingRunRepository.save(run);
        return response(run);
    }

    @Transactional(readOnly = true)
    public MlLifecycleImpactResponse impact(UUID accountId, UUID runId, MlLifecycleAction action) {
        MlTrainingRun run = findOwned(accountId, runId);
        MlLifecycleAction effectiveAction = MlLifecycleAction.orDefault(action);
        long modelReferences = modelVersionRepository.countByTrainingRunId(runId);
        boolean blocked =
            effectiveAction == MlLifecycleAction.DELETE &&
            (modelReferences > 0 || run.getStatus() == MlTrainingRunStatus.SUCCEEDED);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("modelVersions", modelReferences);
        details.put("status", run.getStatus().name());
        String message = blocked
            ? "Training run has model lineage and should be archived instead of deleted"
            : "Training run action is allowed when submitted with an audit reason";
        return new MlLifecycleImpactResponse(
            effectiveAction,
            blocked,
            message,
            List.of(dependency("trainingRun", runId, details))
        );
    }

    @Transactional
    public MlTrainingRunDto delete(
        UUID accountId,
        UUID actorId,
        UUID runId,
        MlLifecycleActionRequest request
    ) {
        MlTrainingRun run = findOwned(accountId, runId);
        String reason = requiredReason(request);
        if (run.getStatus() == MlTrainingRunStatus.DELETED) {
            throw new ApplicationFailure(
                AnalyticsFailure.TRAINING_RUN_NOT_FOUND,
                "ML training run not found"
            );
        }
        long modelReferences = modelVersionRepository.countByTrainingRunId(runId);
        if (modelReferences > 0 || run.getStatus() == MlTrainingRunStatus.SUCCEEDED) {
            throw new MlLifecycleConflictException(
                "TRAINING_RUN_MODEL_REFERENCED",
                "Training run registered or is referenced by model lineage and must be archived instead of deleted",
                dependency(
                    "trainingRun",
                    runId,
                    Map.of("modelVersions", modelReferences, "status", run.getStatus().name())
                )
            );
        }
        if (
            run.getStatus() != MlTrainingRunStatus.FAILED &&
            run.getStatus() != MlTrainingRunStatus.CANCELED
        ) {
            throw new ApplicationFailure(
                AnalyticsFailure.DELETION_NOT_ALLOWED,
                "Only failed or canceled unreferenced training runs can be deleted"
            );
        }
        run.setStatus(MlTrainingRunStatus.DELETED);
        stampLifecycle(run, actorId, reason);
        trainingRunRepository.save(run);
        return response(run);
    }

    private MlTrainingRun findOwned(UUID accountId, UUID runId) {
        MlTrainingRun run = trainingRunRepository
            .findById(runId)
            .orElseThrow(() ->
                new ApplicationFailure(
                    AnalyticsFailure.TRAINING_RUN_NOT_FOUND,
                    "ML training run not found"
                )
            );
        if (!accountId.equals(run.getAccountId())) {
            throw new ApplicationFailure(
                AnalyticsFailure.TRAINING_RUN_NOT_FOUND,
                "ML training run not found"
            );
        }
        return run;
    }

    MlTrainingRunDto response(MlTrainingRun run) {
        return new MlTrainingRunDto(
            run.getId(),
            run.getAccountId(),
            run.getDatasetVersionId(),
            run.getFeatureSnapshotId(),
            run.getModelFamily(),
            run.getAlgorithm(),
            run.getHyperparametersJson(),
            run.getStatus(),
            run.getMetricsJson(),
            run.getArtifactUri(),
            run.getLogsSummary(),
            run.getFailureReason(),
            run.getCreatedBy(),
            run.getCreatedAt(),
            run.getStartedAt(),
            run.getCompletedAt(),
            run.getLeaseOwner(),
            run.getLeaseExpiresAt(),
            run.getHeartbeatAt(),
            run.isCancellationRequested(),
            run.getRetryCount(),
            run.getStaleRecoveredAt()
        );
    }

    private String trainingHyperparameters(MlTrainingRunRequest request) {
        Map<String, Object> values = new LinkedHashMap<>();
        if (request.hyperparametersJson() != null && !request.hyperparametersJson().isBlank()) {
            try {
                values.putAll(
                    objectMapper.readValue(request.hyperparametersJson(), new TypeReference<>() {})
                );
            } catch (JsonProcessingException exception) {
                throw new ApplicationFailure(
                    AnalyticsFailure.TRAINING_REQUEST_INVALID,
                    "hyperparametersJson must be valid JSON object"
                );
            }
        }
        putIfPresent(values, "failureHorizonDays", request.failureHorizonDays());
        putIfPresent(values, "minimumPositiveLabels", request.minimumPositiveLabels());
        putIfPresent(values, "minimumLabelCoverage", request.minimumLabelCoverage());
        putIfPresent(values, "approvalGateProfile", request.approvalGateProfile());
        try {
            return objectMapper.writeValueAsString(values);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(
                "Could not serialize training hyperparameters",
                exception
            );
        }
    }

    private void putIfPresent(Map<String, Object> values, String key, Object value) {
        if (value != null) {
            values.put(key, value);
        }
    }

    private String requiredReason(MlLifecycleActionRequest request) {
        String value = request == null ? null : request.reason();
        if (value == null || value.isBlank()) {
            throw new ApplicationFailure(
                AnalyticsFailure.LIFECYCLE_REASON_REQUIRED,
                "Lifecycle reason is required"
            );
        }
        return value.trim();
    }

    private void stampLifecycle(MlTrainingRun run, UUID actorId, String reason) {
        run.setLifecycleActorId(actorId);
        run.setLifecycleAt(clock.instant());
        run.setLifecycleReason(reason);
    }

    private Map<String, Object> dependency(String type, UUID id, Map<String, Object> details) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("type", type);
        value.put("id", id.toString());
        value.put("details", details);
        return value;
    }
}
