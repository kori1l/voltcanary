package com.voltcanary.analytics.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.analytics.domain.MlDeploymentPolicy;
import com.voltcanary.analytics.domain.MlModelOrigin;
import com.voltcanary.analytics.domain.MlModelVersion;
import com.voltcanary.analytics.dto.MlDeploymentPolicyDto;
import com.voltcanary.analytics.dto.MlModelVersionDto;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class MlModelRegistryResponseMapper {

    private static final String DEMO_MODEL_KEY_PREFIX = "demo-";
    private static final String DEMO_ARTIFACT_PREFIX = "artifact://demo/";
    private static final String SYSTEM_ARTIFACT_PREFIX = "artifact://system/";
    private static final String HEURISTIC_ALGORITHM_MARKER = "heuristic";
    private final ObjectMapper mapper;

    public MlModelVersionDto modelResponse(MlModelVersion model) {
        return new MlModelVersionDto(
            model.getId(),
            model.getAccountId(),
            model.getModelKey(),
            model.getVersion(),
            model.getFamily(),
            model.getAlgorithm(),
            model.getStatus(),
            model.getDatasetVersionId(),
            model.getFeatureSnapshotId(),
            model.getFeatureSchemaHash(),
            model.getArtifactUri(),
            model.getArtifactManifestUri(),
            model.getArtifactHash(),
            model.getArtifactSizeBytes(),
            decode(
                model.getCompatibleDeviceTypesJson(),
                new TypeReference<List<String>>() {},
                List.of()
            ),
            decode(
                model.getSupportedMetricsJson(),
                new TypeReference<List<String>>() {},
                List.of()
            ),
            decode(
                model.getEvaluationMetricsJson(),
                new TypeReference<Map<String, Object>>() {},
                Map.of()
            ),
            modelOrigin(model),
            isDemoModel(model),
            isSystemHeuristic(model),
            model.getApprovedBy(),
            model.getApprovedAt(),
            model.getCreatedAt(),
            model.getTrainingRunId()
        );
    }

    private <T> T decode(String json, TypeReference<T> type, T absent) {
        if (json == null || json.isBlank()) {
            return absent;
        }
        try {
            T value = mapper.readValue(json, type);
            if (value == null) {
                throw new IllegalArgumentException("Metadata cannot be null");
            }
            return value;
        } catch (Exception failure) {
            throw new IllegalStateException("Invalid stored ML model metadata", failure);
        }
    }

    public MlDeploymentPolicyDto policyResponse(MlDeploymentPolicy policy) {
        return new MlDeploymentPolicyDto(
            policy.getId(),
            policy.getAccountId(),
            policy.getScope(),
            policy.getDeviceId(),
            policy.getDeviceType(),
            policy.getModelVersionId(),
            policy.getMode(),
            policy.getCanaryPercent(),
            policy.isFallbackEnabled(),
            policy.getUpdatedBy(),
            policy.getUpdatedAt()
        );
    }

    private MlModelOrigin modelOrigin(MlModelVersion model) {
        if (isDemoModel(model)) {
            return MlModelOrigin.DEMO;
        }
        if (isSystemHeuristic(model)) {
            return MlModelOrigin.SYSTEM_HEURISTIC;
        }
        return MlModelOrigin.TRAINED;
    }

    private boolean isDemoModel(MlModelVersion model) {
        return (
            startsWith(model.getModelKey(), DEMO_MODEL_KEY_PREFIX) ||
            startsWith(model.getArtifactUri(), DEMO_ARTIFACT_PREFIX)
        );
    }

    private boolean isSystemHeuristic(MlModelVersion model) {
        return (
            model.getAccountId() == null ||
            startsWith(model.getArtifactUri(), SYSTEM_ARTIFACT_PREFIX) ||
            contains(model.getAlgorithm(), HEURISTIC_ALGORITHM_MARKER)
        );
    }

    private boolean startsWith(String value, String prefix) {
        return value != null && value.startsWith(prefix);
    }

    private boolean contains(String value, String fragment) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(fragment);
    }
}
