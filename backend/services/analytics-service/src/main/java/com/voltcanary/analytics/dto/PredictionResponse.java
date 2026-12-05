package com.voltcanary.analytics.dto;

import com.voltcanary.analytics.domain.FailureRiskBand;
import com.voltcanary.analytics.domain.FailureRiskDriver;
import com.voltcanary.analytics.domain.PredictionFallbackReason;
import com.voltcanary.analytics.domain.PredictionModelType;
import com.voltcanary.analytics.domain.PredictionPath;
import com.voltcanary.analytics.domain.PredictionStatus;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record PredictionResponse(
    UUID deviceId,
    String modelVersionId,
    String modelFamily,
    String modelName,
    String modelVersion,
    PredictionModelType modelType,
    String modelStatus,
    PredictionStatus predictionStatus,
    String policySource,
    String deploymentMode,
    String resolvedDeviceType,
    Integer canaryPercent,
    Boolean canaryIncluded,
    PredictionPath predictionPath,
    PredictionFallbackReason fallbackReason,
    boolean shadowPrediction,
    double anomalyScore,
    double degradationScore,
    Double failureRiskScore,
    Integer failureHorizonDays,
    FailureRiskBand failureRiskBand,
    double confidence,
    String inputHash,
    List<FailureRiskDriver> riskDrivers,
    Double labelCoverage,
    Map<String, Object> trainingDataWindow,
    List<Map<String, Object>> signals,
    List<String> explanations,
    List<String> recommendedActions,
    Instant createdAt
) {}
