package com.voltcanary.analytics.dto;

import com.voltcanary.common.events.alert.AlertRuleConditionType;
import com.voltcanary.common.events.alert.AlertRuleType;
import com.voltcanary.common.events.alert.AlertSeverity;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record RuleEvaluationRequest(
    UUID deviceId,
    AlertRuleType ruleType,
    String metric,
    AlertRuleConditionType conditionType,
    Double threshold,
    String thresholdUnit,
    Double baselineMultiplier,
    Integer minPoints,
    AlertSeverity severity,
    Instant from,
    Instant to,
    Map<String, Object> config
) {
    public RuleEvaluationRequest(
        UUID deviceId,
        AlertRuleType ruleType,
        String metric,
        AlertRuleConditionType conditionType,
        Double threshold,
        String thresholdUnit,
        Double baselineMultiplier,
        Integer minPoints,
        AlertSeverity severity,
        Instant from,
        Instant to
    ) {
        this(
            deviceId,
            ruleType,
            metric,
            conditionType,
            threshold,
            thresholdUnit,
            baselineMultiplier,
            minPoints,
            severity,
            from,
            to,
            Map.of()
        );
    }
}
