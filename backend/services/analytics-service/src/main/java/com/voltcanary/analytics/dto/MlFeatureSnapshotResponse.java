package com.voltcanary.analytics.dto;

import com.voltcanary.analytics.domain.MlFeatureSnapshotStatus;
import java.time.Instant;
import java.util.UUID;

public record MlFeatureSnapshotResponse(
    UUID id,
    UUID accountId,
    UUID datasetVersionId,
    String featureSetVersion,
    String codeConfigVersion,
    String featureSchemaHash,
    String featureDataHash,
    String featureConfigHash,
    long rowCount,
    long rejectedRowCount,
    String artifactUri,
    String immutableRowReference,
    String modelFamily,
    Integer horizonDays,
    String featureTemplateId,
    String featureTemplateVersion,
    MlFeatureSnapshotStatus lifecycleStatus,
    Instant createdAt
) {}
