package com.voltcanary.analytics.dto;

import com.voltcanary.common.events.alert.AlertRuleConditionType;
import com.voltcanary.common.events.alert.AlertRuleType;
import com.voltcanary.common.events.alert.AlertSeverity;
import java.math.BigDecimal;
import java.util.UUID;

public record AlertRuleSnapshot(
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
    public java.time.Duration openingDelay() {
        return config != null &&
            config.get(
                    com.voltcanary.common.events.analytics.ThresholdWindowEvent.OPENING_DELAY_SECONDS
                ) instanceof
                Number seconds
            ? java.time.Duration.ofSeconds(seconds.longValue())
            : java.time.Duration.ZERO;
    }

    public boolean autoRecovery() {
        return (
            config != null &&
            Boolean.TRUE.equals(
                config.get(
                    com.voltcanary.common.events.analytics.ThresholdWindowEvent.AUTO_RECOVERY
                )
            )
        );
    }

    public AlertRuleSnapshot(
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
