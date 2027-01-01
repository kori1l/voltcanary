package com.voltcanary.analytics.recommendation;

import com.voltcanary.analytics.anomaly.BuiltInAnomalyRule;
import com.voltcanary.analytics.domain.Anomaly;
import com.voltcanary.analytics.domain.FindingStatus;
import com.voltcanary.analytics.domain.Recommendation;
import com.voltcanary.analytics.domain.RecommendationPriority;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class RecommendationGenerator {

    public List<Recommendation> generate(UUID deviceId, List<Anomaly> anomalies, Instant now) {
        List<Recommendation> recommendations = new ArrayList<>();
        for (Anomaly anomaly : anomalies) {
            BuiltInAnomalyRule.of(anomaly.getType())
                .flatMap(rule -> recommendation(deviceId, rule, now))
                .ifPresent(recommendations::add);
        }
        return recommendations;
    }

    private Optional<Recommendation> recommendation(
        UUID deviceId,
        BuiltInAnomalyRule rule,
        Instant now
    ) {
        return switch (rule) {
            case CONSUMPTION_GROWTH -> Optional.of(
                recommendation(
                    deviceId,
                    "Check consumption growth",
                    "Average consumption increased compared to baseline. Check operating mode and external conditions. If the anomaly repeats, maintenance is recommended.",
                    now
                )
            );
            case POWER_SPIKE -> Optional.of(
                recommendation(
                    deviceId,
                    "Check power conditions",
                    "A power spike was detected above the normal range. Check device load and power conditions.",
                    now
                )
            );
            case LONG_CYCLE -> Optional.empty();
        };
    }

    private Recommendation recommendation(
        UUID deviceId,
        String title,
        String description,
        Instant now
    ) {
        Recommendation recommendation = new Recommendation();
        recommendation.setId(UUID.randomUUID());
        recommendation.setDeviceId(deviceId);
        recommendation.setTitle(title);
        recommendation.setDescription(description);
        recommendation.setPriority(RecommendationPriority.MEDIUM);
        recommendation.setStatus(FindingStatus.ACTIVE);
        recommendation.setCreatedAt(now);
        return recommendation;
    }
}
