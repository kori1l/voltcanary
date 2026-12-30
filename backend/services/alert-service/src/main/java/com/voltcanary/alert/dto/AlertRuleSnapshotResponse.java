package com.voltcanary.alert.dto;

import com.voltcanary.common.events.alert.AlertRuleConditionType;
import com.voltcanary.common.events.alert.AlertRuleType;
import com.voltcanary.common.events.alert.AlertSeverity;
import java.math.BigDecimal;
import java.util.UUID;

public record AlertRuleSnapshotResponse(
    UUID id,
    AlertRuleType ruleType,
    boolean enabled,
    String metric,
    AlertRuleConditionType conditionType,
    BigDecimal threshold,
    BigDecimal baselineMultiplier,
    Integer minPoints,
    AlertSeverity severity,
    Integer cooldownSeconds,
    Integer deduplicationWindowSeconds,
    int version,
    String thresholdUnit,
    java.util.Map<String, Object> config,
    java.time.Instant updatedAt
) {
    public AlertRuleSnapshotResponse(
        UUID id,
        AlertRuleType ruleType,
        boolean enabled,
        String metric,
        AlertRuleConditionType conditionType,
        BigDecimal threshold,
        BigDecimal baselineMultiplier,
        Integer minPoints,
        AlertSeverity severity,
        Integer cooldownSeconds,
        Integer deduplicationWindowSeconds,
        int version
    ) {
        this(
            id,
            ruleType,
            enabled,
            metric,
            conditionType,
            threshold,
            baselineMultiplier,
            minPoints,
            severity,
            cooldownSeconds,
            deduplicationWindowSeconds,
            version,
            null,
            java.util.Map.of(),
            null
        );
    }
}
