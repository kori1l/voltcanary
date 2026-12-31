package com.voltcanary.analytics.domain;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public enum MlLifecycleFilter {
    DEFAULT,
    ACTIVE,
    ALL,
    FAILED,
    ARCHIVED,
    DELETED;

    public static final String DEFAULT_QUERY_VALUE = "default";

    public static MlLifecycleFilter parse(String value) {
        return value == null || value.isBlank()
            ? DEFAULT
            : switch (value.trim().toUpperCase(Locale.ROOT)) {
                  case "CURRENT" -> ACTIVE;
                  default -> valueOf(value.trim().toUpperCase(Locale.ROOT));
              };
    }

    public static MlLifecycleFilter orDefault(MlLifecycleFilter value) {
        return Objects.requireNonNullElse(value, DEFAULT);
    }

    public boolean latestDatasetsOnly() {
        return this == DEFAULT || this == ACTIVE;
    }

    public List<MlDatasetStatus> datasetStatuses() {
        return switch (this) {
            case DEFAULT, ACTIVE -> List.of(
                MlDatasetStatus.DRAFT,
                MlDatasetStatus.VALIDATING,
                MlDatasetStatus.READY,
                MlDatasetStatus.FAILED
            );
            case ARCHIVED -> List.of(MlDatasetStatus.ARCHIVED);
            case DELETED -> List.of(MlDatasetStatus.DELETED);
            case FAILED -> List.of(MlDatasetStatus.FAILED);
            case ALL -> List.of(MlDatasetStatus.values());
        };
    }

    public boolean matchesModel(MlModelStatus status) {
        return switch (this) {
            case ALL -> true;
            case FAILED -> status == MlModelStatus.REJECTED;
            case ARCHIVED -> status == MlModelStatus.ARCHIVED;
            case DELETED -> status == MlModelStatus.DELETED;
            case DEFAULT, ACTIVE -> status != MlModelStatus.ARCHIVED &&
                status != MlModelStatus.DELETED;
        };
    }

    public boolean matchesPolicy(MlDeploymentPolicy policy) {
        return switch (this) {
            case ALL -> true;
            case ACTIVE -> policy.getDeletedAt() == null &&
                policy.getMode() != MlDeploymentMode.DISABLED;
            case FAILED, ARCHIVED -> policy.getDeletedAt() == null &&
                policy.getMode() == MlDeploymentMode.DISABLED;
            case DELETED -> policy.getDeletedAt() != null;
            case DEFAULT -> policy.getDeletedAt() == null;
        };
    }

    public List<MlTrainingRunStatus> trainingStatuses() {
        return Arrays.stream(MlTrainingRunStatus.values())
            .filter(
                status ->
                    switch (this) {
                        case ALL -> true;
                        case FAILED -> status == MlTrainingRunStatus.FAILED ||
                            status == MlTrainingRunStatus.CANCELED;
                        case ARCHIVED -> status == MlTrainingRunStatus.ARCHIVED;
                        case DELETED -> status == MlTrainingRunStatus.DELETED;
                        case DEFAULT, ACTIVE -> status != MlTrainingRunStatus.ARCHIVED &&
                            status != MlTrainingRunStatus.DELETED;
                    }
            )
            .toList();
    }
}
