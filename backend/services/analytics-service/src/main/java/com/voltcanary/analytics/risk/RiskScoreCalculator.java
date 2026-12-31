package com.voltcanary.analytics.risk;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.analytics.anomaly.BuiltInAnomalyRule;
import com.voltcanary.analytics.domain.Anomaly;
import com.voltcanary.analytics.domain.RiskLevel;
import com.voltcanary.analytics.domain.RiskScore;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class RiskScoreCalculator {

    private static final int STRONG_ANOMALY_WEIGHT = 30;
    private static final int MODERATE_ANOMALY_WEIGHT = 20;

    private final ObjectMapper objectMapper;

    public RiskScore calculate(
        UUID deviceId,
        List<Anomaly> anomalies,
        int sampleCount,
        Instant windowStart,
        Instant windowEnd,
        String inputHash,
        Instant now
    ) {
        int score = 0;
        List<Map<String, Object>> factors = new ArrayList<>();
        for (Anomaly anomaly : anomalies) {
            int weight = BuiltInAnomalyRule.of(anomaly.getType())
                .map(RiskScoreCalculator::weight)
                .orElse(0);
            score += weight;
            factors.add(
                Map.of(
                    "code",
                    "ANOMALY_" + anomaly.getType(),
                    "weight",
                    weight,
                    "severity",
                    anomaly.getSeverity(),
                    "ruleId",
                    anomaly.getRuleId() == null ? anomaly.getType() : anomaly.getRuleId()
                )
            );
        }
        if (sampleCount < 3) {
            score += 10;
            factors.add(
                Map.of("code", "LOW_SAMPLE_SIZE", "weight", 10, "sampleCount", sampleCount)
            );
        }
        if (sampleCount == 0) {
            score += 10;
            factors.add(Map.of("code", "NO_TELEMETRY", "weight", 10));
        }
        score = Math.min(100, score);

        RiskScore riskScore = new RiskScore();
        riskScore.setId(
            UUID.nameUUIDFromBytes(
                (deviceId + ":" + windowStart + ":" + windowEnd + ":" + inputHash).getBytes(
                    StandardCharsets.UTF_8
                )
            )
        );
        riskScore.setDeviceId(deviceId);
        riskScore.setScore(score);
        riskScore.setLevel(RiskLevel.of(score));
        riskScore.setExplanationJson(
            writeJson(
                Map.of(
                    "modelVersion",
                    "risk-basic-v2",
                    "sampleCount",
                    sampleCount,
                    "factors",
                    factors,
                    "cap",
                    100
                )
            )
        );
        riskScore.setWindowStart(windowStart);
        riskScore.setWindowEnd(windowEnd);
        riskScore.setInputHash(inputHash);
        riskScore.setCalculatedAt(now);
        return riskScore;
    }

    private static int weight(BuiltInAnomalyRule rule) {
        return switch (rule) {
            case POWER_SPIKE, CONSUMPTION_GROWTH -> STRONG_ANOMALY_WEIGHT;
            case LONG_CYCLE -> MODERATE_ANOMALY_WEIGHT;
        };
    }

    private String writeJson(Map<String, Object> values) {
        try {
            return objectMapper.writeValueAsString(values);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Failed to write risk explanation JSON", exception);
        }
    }
}
