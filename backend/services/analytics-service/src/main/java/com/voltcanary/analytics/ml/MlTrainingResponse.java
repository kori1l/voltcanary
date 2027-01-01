package com.voltcanary.analytics.ml;

import com.voltcanary.analytics.domain.MlTrainingRunStatus;
import java.util.Map;

public record MlTrainingResponse(
    String runId,
    MlTrainingRunStatus status,
    String datasetVersionId,
    String modelVersionId,
    String modelVersion,
    String artifactUri,
    String manifestUri,
    String artifactHash,
    Long artifactSizeBytes,
    Map<String, Object> metrics
) {}
