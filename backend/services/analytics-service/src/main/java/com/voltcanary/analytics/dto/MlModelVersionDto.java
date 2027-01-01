package com.voltcanary.analytics.dto;

import com.voltcanary.analytics.domain.MlModelFamily;
import com.voltcanary.analytics.domain.MlModelOrigin;
import com.voltcanary.analytics.domain.MlModelStatus;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record MlModelVersionDto(
    UUID id,
    UUID accountId,
    String modelKey,
    int version,
    MlModelFamily family,
    String algorithm,
    MlModelStatus status,
    UUID datasetVersionId,
    UUID featureSnapshotId,
    String featureSchemaHash,
    String artifactUri,
    String artifactManifestUri,
    String artifactHash,
    Long artifactSizeBytes,
    List<String> compatibleDeviceTypes,
    List<String> supportedMetrics,
    Map<String, Object> evaluationMetrics,
    MlModelOrigin modelOrigin,
    boolean demoModel,
    boolean systemHeuristic,
    UUID approvedBy,
    Instant approvedAt,
    Instant createdAt,
    UUID trainingRunId
) {
    public MlModelVersionDto {
        compatibleDeviceTypes = List.copyOf(compatibleDeviceTypes);
        supportedMetrics = List.copyOf(supportedMetrics);
        evaluationMetrics = Collections.unmodifiableMap(new LinkedHashMap<>(evaluationMetrics));
    }
}
