package com.voltcanary.analytics.service;

import com.voltcanary.analytics.domain.FindingStatus;
import com.voltcanary.analytics.domain.MlInferenceRiskLevel;
import com.voltcanary.analytics.domain.PredictionResult;
import com.voltcanary.analytics.domain.Recommendation;
import com.voltcanary.analytics.domain.RecommendationPriority;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AnalyticsMlRecommendationService {

    private final AnalyticsPredictionTraceService traceService;

    public List<Recommendation> mlRecommendations(
        UUID deviceId,
        PredictionResult prediction,
        Instant now
    ) {
        if (prediction == null || prediction.getPredictionJson() == null) {
            return List.of();
        }
        Map<String, Object> values = traceService.readJson(prediction.getPredictionJson());
        RecommendationPriority priority = priority(
            prediction.getRiskLevel() == null
                ? string(values.get("riskLevel"))
                : prediction.getRiskLevel()
        );
        if (priority == null) {
            return List.of();
        }
        Object actions = values.get("recommendedActions");
        if (!(actions instanceof List<?> actionList) || actionList.isEmpty()) {
            return List.of();
        }
        Object signals = values.get("signals");
        List<String> signalDescriptions =
            signals instanceof List<?> signalList
                ? signalList.stream().map(Object::toString).limit(3).toList()
                : List.of();
        return actionList
            .stream()
            .map(Object::toString)
            .filter(action -> !action.isBlank())
            .map(action -> mlRecommendation(deviceId, action, signalDescriptions, priority, now))
            .toList();
    }

    private Recommendation mlRecommendation(
        UUID deviceId,
        String action,
        List<String> signalDescriptions,
        RecommendationPriority priority,
        Instant now
    ) {
        Recommendation recommendation = new Recommendation();
        recommendation.setId(UUID.randomUUID());
        recommendation.setDeviceId(deviceId);
        recommendation.setTitle("Review ML prediction signal");
        recommendation.setDescription(
            signalDescriptions.isEmpty()
                ? action
                : action + " Signals: " + String.join("; ", signalDescriptions)
        );
        recommendation.setPriority(priority);
        recommendation.setStatus(FindingStatus.ACTIVE);
        recommendation.setCreatedAt(now);
        return recommendation;
    }

    /** Returns null for a risk that needs no recommendation: low, unknown or missing. */
    private RecommendationPriority priority(String riskLevel) {
        if (
            MlInferenceRiskLevel.CRITICAL.name().equals(riskLevel) ||
            MlInferenceRiskLevel.HIGH.name().equals(riskLevel)
        ) {
            return RecommendationPriority.HIGH;
        }
        return MlInferenceRiskLevel.MEDIUM.name().equals(riskLevel)
            ? RecommendationPriority.MEDIUM
            : null;
    }

    private String string(Object value) {
        return value == null ? "" : value.toString();
    }
}
