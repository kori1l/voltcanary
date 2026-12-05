package com.voltcanary.analytics.ml;

import com.voltcanary.analytics.domain.FailureRiskBand;
import com.voltcanary.analytics.domain.FailureRiskDriver;
import com.voltcanary.analytics.domain.MlInferenceRiskLevel;
import com.voltcanary.analytics.domain.MlInferenceStatus;
import com.voltcanary.analytics.domain.MlRuntimeModelType;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record MlInferenceResponse(
    UUID deviceId,
    String modelVersionId,
    String modelFamily,
    String modelName,
    String modelVersion,
    MlRuntimeModelType modelType,
    String modelStatus,
    MlInferenceStatus predictionStatus,
    double anomalyScore,
    double degradationScore,
    Double failureRiskScore,
    Integer failureHorizonDays,
    FailureRiskBand failureRiskBand,
    MlInferenceRiskLevel riskLevel,
    double confidence,
    List<FailureRiskDriver> riskDrivers,
    Double labelCoverage,
    Map<String, Object> trainingDataWindow,
    List<Map<String, Object>> signals,
    List<String> explanations,
    List<String> recommendedActions,
    String inputHash
) {
    public MlInferenceResponse {
        java.util.Objects.requireNonNull(modelType, "Inference model type is required");
        java.util.Objects.requireNonNull(deviceId, "Inference device is required");
        java.util.Objects.requireNonNull(predictionStatus, "Inference status is required");
        java.util.Objects.requireNonNull(riskLevel, "Inference risk level is required");
    }

    public MlInferenceResponse(
        UUID deviceId,
        String modelVersionId,
        String modelName,
        String modelVersion,
        MlRuntimeModelType modelType,
        String modelStatus,
        MlInferenceStatus predictionStatus,
        double anomalyScore,
        double degradationScore,
        MlInferenceRiskLevel riskLevel,
        double confidence,
        List<Map<String, Object>> signals,
        List<String> explanations,
        List<String> recommendedActions,
        String inputHash
    ) {
        this(
            deviceId,
            modelVersionId,
            null,
            modelName,
            modelVersion,
            modelType,
            modelStatus,
            predictionStatus,
            anomalyScore,
            degradationScore,
            null,
            null,
            null,
            riskLevel,
            confidence,
            List.of(),
            null,
            Map.of(),
            signals,
            explanations,
            recommendedActions,
            inputHash
        );
    }

    public MlInferenceResponse(
        UUID deviceId,
        String modelName,
        String modelVersion,
        MlRuntimeModelType modelType,
        String modelStatus,
        MlInferenceStatus predictionStatus,
        double anomalyScore,
        double degradationScore,
        MlInferenceRiskLevel riskLevel,
        double confidence,
        List<Map<String, Object>> signals,
        List<String> explanations,
        List<String> recommendedActions,
        String inputHash
    ) {
        this(
            deviceId,
            null,
            null,
            modelName,
            modelVersion,
            modelType,
            modelStatus,
            predictionStatus,
            anomalyScore,
            degradationScore,
            null,
            null,
            null,
            riskLevel,
            confidence,
            List.of(),
            null,
            Map.of(),
            signals,
            explanations,
            recommendedActions,
            inputHash
        );
    }

    public MlInferenceResponse(
        UUID deviceId,
        String modelVersion,
        double anomalyScore,
        double degradationScore,
        MlInferenceRiskLevel riskLevel,
        double confidence,
        List<String> explanations
    ) {
        this(
            deviceId,
            null,
            null,
            modelVersion,
            modelVersion,
            MlRuntimeModelType.BASELINE_HEURISTIC,
            "",
            MlInferenceStatus.BASELINE_HEURISTIC,
            anomalyScore,
            degradationScore,
            null,
            null,
            null,
            riskLevel,
            confidence,
            List.of(),
            null,
            Map.of(),
            List.of(),
            explanations,
            List.of(),
            ""
        );
    }
}
