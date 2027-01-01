package com.voltcanary.analytics.dto;

import com.voltcanary.common.events.alert.AlertRuleConditionType;
import com.voltcanary.common.events.alert.AlertRuleType;
import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.events.analytics.ThresholdWindowEvent;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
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
    Map<String, Object> config,
    Instant updatedAt
) {
    public Duration openingDelay() {
        return config != null &&
            config.get(ThresholdWindowEvent.OPENING_DELAY_SECONDS) instanceof Number seconds
            ? Duration.ofSeconds(seconds.longValue())
            : Duration.ZERO;
    }

    public boolean autoRecovery() {
        return (
            config != null && Boolean.TRUE.equals(config.get(ThresholdWindowEvent.AUTO_RECOVERY))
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
            Map.of(),
            null
        );
    }
}
