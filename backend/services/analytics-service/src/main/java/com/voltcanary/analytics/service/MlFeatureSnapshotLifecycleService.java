package com.voltcanary.analytics.service;

import com.voltcanary.analytics.domain.AnalyticsFailure;
import com.voltcanary.analytics.domain.MlFeatureSnapshot;
import com.voltcanary.analytics.domain.MlFeatureSnapshotStatus;
import com.voltcanary.analytics.domain.MlLifecycleAction;
import com.voltcanary.analytics.dto.MlFeatureSnapshotResponse;
import com.voltcanary.analytics.dto.MlLifecycleActionRequest;
import com.voltcanary.analytics.dto.MlLifecycleImpactResponse;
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
public class MlFeatureSnapshotLifecycleService {

    private final MlFeatureSnapshotRepository featureSnapshotRepository;
    private final MlTrainingRunRepository trainingRunRepository;
    private final MlModelVersionRepository modelVersionRepository;
    private final MlFeatureSnapshotResponseMapper mapper;
    private final Clock clock;

    @Transactional
    public MlFeatureSnapshotResponse archive(
        UUID accountId,
        UUID actorId,
        UUID featureSnapshotId,
        MlLifecycleActionRequest request
    ) {
        MlFeatureSnapshot snapshot = findOwnedSnapshot(accountId, featureSnapshotId);
        String reason = requiredReason(request);
        if (snapshot.getLifecycleStatus() == MlFeatureSnapshotStatus.DELETED) {
            throw new ApplicationFailure(
                AnalyticsFailure.FEATURE_SNAPSHOT_NOT_FOUND,
                "ML feature snapshot not found"
            );
        }
        stampLifecycle(snapshot, MlFeatureSnapshotStatus.ARCHIVED, actorId, reason);
        featureSnapshotRepository.save(snapshot);
        return mapper.response(snapshot);
    }

    @Transactional(readOnly = true)
    public MlLifecycleImpactResponse impact(
        UUID accountId,
        UUID featureSnapshotId,
        MlLifecycleAction action
    ) {
        MlFeatureSnapshot snapshot = findOwnedSnapshot(accountId, featureSnapshotId);
        MlLifecycleAction effectiveAction = MlLifecycleAction.orDefault(action);
        Map<String, Long> dependencies = featureSnapshotDependencies(featureSnapshotId);
        boolean blocked =
            effectiveAction == MlLifecycleAction.DELETE &&
            dependencies
                .values()
                .stream()
                .anyMatch(count -> count > 0);
        List<Map<String, Object>> dependencySummary =
            effectiveAction == MlLifecycleAction.DELETE
                ? List.of(dependency("featureSnapshot", featureSnapshotId, dependencies))
                : List.of(
                      dependency(
                          "featureSnapshot",
                          featureSnapshotId,
                          Map.of("status", snapshot.getLifecycleStatus())
                      )
                  );
        String message = blocked
            ? "Feature snapshot is referenced and should be archived instead of deleted"
            : "Feature snapshot action is allowed when submitted with an audit reason";
        return new MlLifecycleImpactResponse(effectiveAction, blocked, message, dependencySummary);
    }

    @Transactional
    public MlFeatureSnapshotResponse delete(
        UUID accountId,
        UUID actorId,
        UUID featureSnapshotId,
        MlLifecycleActionRequest request
    ) {
        MlFeatureSnapshot snapshot = findOwnedSnapshot(accountId, featureSnapshotId);
        String reason = requiredReason(request);
        if (snapshot.getLifecycleStatus() == MlFeatureSnapshotStatus.DELETED) {
            throw new ApplicationFailure(
                AnalyticsFailure.FEATURE_SNAPSHOT_NOT_FOUND,
                "ML feature snapshot not found"
            );
        }
        Map<String, Long> dependencies = featureSnapshotDependencies(featureSnapshotId);
        if (
            dependencies
                .values()
                .stream()
                .anyMatch(count -> count > 0)
        ) {
            throw new MlLifecycleConflictException(
                "FEATURE_SNAPSHOT_REFERENCED",
                "Feature snapshot is referenced by training or model lineage and must be archived instead of deleted",
                dependency("featureSnapshot", featureSnapshotId, dependencies)
            );
        }
        stampLifecycle(snapshot, MlFeatureSnapshotStatus.DELETED, actorId, reason);
        featureSnapshotRepository.save(snapshot);
        return mapper.response(snapshot);
    }

    private Map<String, Long> featureSnapshotDependencies(UUID featureSnapshotId) {
        Map<String, Long> dependencies = new LinkedHashMap<>();
        dependencies.put(
            "trainingRuns",
            trainingRunRepository.countByFeatureSnapshotId(featureSnapshotId)
        );
        dependencies.put(
            "modelVersions",
            modelVersionRepository.countByFeatureSnapshotId(featureSnapshotId)
        );
        return dependencies;
    }

    private MlFeatureSnapshot findOwnedSnapshot(UUID accountId, UUID featureSnapshotId) {
        MlFeatureSnapshot snapshot = featureSnapshotRepository
            .findById(featureSnapshotId)
            .orElseThrow(() ->
                new ApplicationFailure(
                    AnalyticsFailure.FEATURE_SNAPSHOT_NOT_FOUND,
                    "ML feature snapshot not found"
                )
            );
        if (!accountId.equals(snapshot.getAccountId())) {
            throw new ApplicationFailure(
                AnalyticsFailure.FEATURE_SNAPSHOT_NOT_FOUND,
                "ML feature snapshot not found"
            );
        }
        return snapshot;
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

    private void stampLifecycle(
        MlFeatureSnapshot snapshot,
        MlFeatureSnapshotStatus status,
        UUID actorId,
        String reason
    ) {
        snapshot.setLifecycleStatus(status);
        snapshot.setLifecycleActorId(actorId);
        snapshot.setLifecycleAt(clock.instant());
        snapshot.setLifecycleReason(reason);
    }

    private Map<String, Object> dependency(String type, UUID id, Map<String, ?> details) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("type", type);
        value.put("id", id.toString());
        value.put("details", details);
        return value;
    }
}
