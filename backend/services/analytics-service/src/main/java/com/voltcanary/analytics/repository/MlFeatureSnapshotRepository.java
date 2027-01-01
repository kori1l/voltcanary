package com.voltcanary.analytics.repository;

import com.voltcanary.analytics.domain.MlFeatureSnapshot;
import com.voltcanary.analytics.domain.MlFeatureSnapshotStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MlFeatureSnapshotRepository extends JpaRepository<MlFeatureSnapshot, UUID> {
    List<MlFeatureSnapshot> findByAccountIdAndLifecycleStatusOrderByCreatedAtDesc(
        UUID accountId,
        MlFeatureSnapshotStatus lifecycleStatus
    );
    List<MlFeatureSnapshot> findByAccountIdAndDatasetVersionIdAndLifecycleStatusOrderByCreatedAtDesc(
        UUID accountId,
        UUID datasetVersionId,
        MlFeatureSnapshotStatus lifecycleStatus
    );
    List<MlFeatureSnapshot> findByDatasetVersionIdOrderByCreatedAtDesc(UUID datasetVersionId);
    long countByDatasetVersionId(UUID datasetVersionId);
    Optional<MlFeatureSnapshot> findFirstByDatasetVersionIdAndFeatureSchemaHashOrderByCreatedAtDesc(
        UUID datasetVersionId,
        String featureSchemaHash
    );
}
