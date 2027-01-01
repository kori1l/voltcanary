package com.voltcanary.analytics.service;

import com.voltcanary.analytics.dto.AlertRuleSnapshot;
import com.voltcanary.analytics.telemetry.TelemetryChartResponse;
import com.voltcanary.common.events.alert.AlertRuleConditionType;
import com.voltcanary.common.events.analytics.ThresholdWindowEvent;
import com.voltcanary.common.events.analytics.ThresholdWindowEvent.Observation;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;

final class ThresholdWindows {

    private ThresholdWindows() {}

    static List<ThresholdWindowEvent> evaluate(AnalyticsInputReader.Input input) {
        var windows = new ArrayList<ThresholdWindowEvent>();
        for (var rule : input.rules()) {
            if (!rule.enabled() || !rule.autoRecovery()) {
                continue;
            }
            var changes = changes(
                rule,
                input.device(),
                input.chartByMetric().get(rule.metric()),
                input.to()
            );
            String key = input.device() + ":" + rule.id() + ":" + rule.version() + ":" + changes;
            windows.add(
                new ThresholdWindowEvent(
                    UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)),
                    input.device(),
                    rule.id(),
                    rule.version(),
                    changes
                )
            );
        }
        return windows;
    }

    static List<Observation> changes(
        AlertRuleSnapshot rule,
        UUID device,
        TelemetryChartResponse chart,
        Instant through
    ) {
        if (
            chart == null ||
            chart.points() == null ||
            !device.equals(chart.deviceId()) ||
            !rule.metric().equals(chart.metric()) ||
            rule.updatedAt() == null ||
            rule.threshold() == null ||
            (rule.conditionType() != AlertRuleConditionType.ABOVE_THRESHOLD &&
                rule.conditionType() != AlertRuleConditionType.BELOW_THRESHOLD)
        ) {
            return List.of();
        }
        var states = new TreeMap<Instant, Boolean>();
        for (var point : chart.points()) {
            if (
                point.timestamp() == null ||
                !point.timestamp().isAfter(rule.updatedAt()) ||
                point.timestamp().isAfter(through) ||
                !Double.isFinite(point.value())
            ) {
                continue;
            }
            int comparison = BigDecimal.valueOf(point.value()).compareTo(rule.threshold());
            boolean exceeded =
                rule.conditionType() == AlertRuleConditionType.ABOVE_THRESHOLD
                    ? comparison > 0
                    : comparison < 0;
            states.merge(point.timestamp(), exceeded, Boolean::logicalOr);
        }
        List<Observation> result = new ArrayList<>();
        Instant exceededSince = null;
        for (var state : states.entrySet()) {
            var at = state.getKey();
            boolean exceeded = state.getValue();
            if (!exceeded) {
                exceededSince = null;
            } else if (exceededSince == null) {
                exceededSince = at;
            }
            // A reading inside the delay is neither an opening nor a recovery.
            if (
                exceeded && Duration.between(exceededSince, at).compareTo(rule.openingDelay()) < 0
            ) {
                continue;
            }
            if (
                result.isEmpty() ||
                result.getLast().exceeded() != exceeded ||
                at.equals(states.lastKey())
            ) {
                result.add(new Observation(at, exceeded));
            }
        }
        return result;
    }
}
