package com.voltcanary.analytics.anomaly;

import com.voltcanary.analytics.anomaly.ConfiguredRulePolicy;
import com.voltcanary.analytics.baseline.BaselineStats;
import com.voltcanary.analytics.domain.Anomaly;
import com.voltcanary.analytics.domain.FindingStatus;
import com.voltcanary.analytics.dto.AlertRuleSnapshot;
import com.voltcanary.analytics.telemetry.TelemetryChartResponse;
import com.voltcanary.common.events.alert.AlertSeverity;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class UserRuleAnomalyDetector {

    public List<Anomaly> detect(
        UUID deviceId,
        AlertRuleSnapshot rule,
        TelemetryChartResponse chart,
        BaselineStats baseline,
        Instant windowStart,
        Instant windowEnd,
        String inputHash,
        Instant now
    ) {
        if (
            rule == null ||
            !rule.enabled() ||
            rule.ruleType() == null ||
            rule.conditionType() == null ||
            (rule.config() != null && rule.config().containsKey("variable")) ||
            chart == null ||
            chart.points() == null ||
            chart.points().isEmpty()
        ) {
            return List.of();
        }
        List<TelemetryChartResponse.Point> points = chart
            .points()
            .stream()
            .sorted(Comparator.comparing(TelemetryChartResponse.Point::timestamp))
            .toList();
        boolean matched = switch (rule.conditionType()) {
            case ABOVE_THRESHOLD -> rule.threshold() != null &&
                points.stream().anyMatch(point -> point.value() > rule.threshold().doubleValue());
            case BELOW_THRESHOLD -> rule.threshold() != null &&
                points.stream().anyMatch(point -> point.value() < rule.threshold().doubleValue());
            case BASELINE_MULTIPLIER -> rule.baselineMultiplier() != null &&
                baseline != null &&
                baseline.sampleCount() > 0 &&
                baseline.max() > baseline.mean() * rule.baselineMultiplier().doubleValue();
            case GROWTH_RATE -> matchesGrowth(points, rule);
            case LONG_HIGH_RUN -> matchesLongHighRun(points, baseline, rule);
            case MISSING_TELEMETRY -> false;
        };
        if (!matched) {
            return List.of();
        }
        return List.of(anomaly(deviceId, rule, windowStart, windowEnd, inputHash, now));
    }

    private boolean matchesGrowth(
        List<TelemetryChartResponse.Point> points,
        AlertRuleSnapshot rule
    ) {
        int minPoints =
            rule.minPoints() == null ? ConfiguredRulePolicy.MIN_GROWTH_POINTS : rule.minPoints();
        if (points.size() < minPoints) {
            return false;
        }
        int midpoint = points.size() / ConfiguredRulePolicy.WINDOW_HALVES;
        double firstAverage = average(points.subList(0, midpoint));
        double secondAverage = average(points.subList(midpoint, points.size()));
        double multiplier =
            rule.baselineMultiplier() == null
                ? ConfiguredRulePolicy.DEFAULT_GROWTH_MULTIPLIER
                : rule.baselineMultiplier().doubleValue();
        return firstAverage > 0 && secondAverage > firstAverage * multiplier;
    }

    private boolean matchesLongHighRun(
        List<TelemetryChartResponse.Point> points,
        BaselineStats baseline,
        AlertRuleSnapshot rule
    ) {
        int minPoints =
            rule.minPoints() == null ? ConfiguredRulePolicy.MIN_LONG_RUN_POINTS : rule.minPoints();
        if (baseline == null || baseline.sampleCount() == 0 || points.size() < minPoints) {
            return false;
        }
        long highRun = points
            .stream()
            .filter(point -> point.value() > baseline.p90())
            .count();
        return (
            highRun >=
            Math.max(
                ConfiguredRulePolicy.MIN_HIGH_RUN_MATCHES,
                points.size() / ConfiguredRulePolicy.WINDOW_HALVES
            )
        );
    }

    private double average(List<TelemetryChartResponse.Point> points) {
        return points.stream().mapToDouble(TelemetryChartResponse.Point::value).average().orElse(0);
    }

    private Anomaly anomaly(
        UUID deviceId,
        AlertRuleSnapshot rule,
        Instant windowStart,
        Instant windowEnd,
        String inputHash,
        Instant now
    ) {
        Anomaly anomaly = new Anomaly();
        String ruleId = rule.id().toString();
        anomaly.setId(
            UUID.nameUUIDFromBytes(
                (
                    deviceId +
                    ":" +
                    ruleId +
                    ":" +
                    windowStart +
                    ":" +
                    windowEnd +
                    ":" +
                    inputHash
                ).getBytes(StandardCharsets.UTF_8)
            )
        );
        anomaly.setDeviceId(deviceId);
        anomaly.setType(rule.ruleType().name());
        anomaly.setSeverity(effectiveSeverity(rule.severity()).name());
        anomaly.setScore(score(rule.severity()));
        anomaly.setDescription(description(rule));
        anomaly.setRuleId(ruleId);
        anomaly.setRuleVersion(String.valueOf(rule.version()));
        anomaly.setWindowStart(windowStart);
        anomaly.setWindowEnd(windowEnd);
        anomaly.setInputHash(inputHash);
        anomaly.setStatus(FindingStatus.ACTIVE);
        anomaly.setDetectedAt(now);
        return anomaly;
    }

    private String description(AlertRuleSnapshot rule) {
        return switch (rule.ruleType()) {
            case POWER_SPIKE -> "A configured power spike rule matched recent telemetry.";
            case CONSUMPTION_GROWTH -> "A configured consumption growth rule matched recent telemetry.";
            case LONG_CYCLE -> "A configured long-cycle rule matched recent telemetry.";
            case OFFLINE, THRESHOLD, CUSTOM -> "A configured alert rule matched recent telemetry.";
        };
    }

    private double score(AlertSeverity severity) {
        return switch (effectiveSeverity(severity)) {
            case CRITICAL -> ConfiguredRulePolicy.CRITICAL_SCORE;
            case HIGH -> ConfiguredRulePolicy.HIGH_SCORE;
            case WARNING -> ConfiguredRulePolicy.WARNING_SCORE;
            case INFO -> ConfiguredRulePolicy.INFO_SCORE;
        };
    }

    private AlertSeverity effectiveSeverity(AlertSeverity severity) {
        return severity == null ? AlertSeverity.WARNING : severity;
    }
}
