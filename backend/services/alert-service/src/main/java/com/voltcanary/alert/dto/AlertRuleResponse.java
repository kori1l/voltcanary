package com.voltcanary.alert.dto;

import com.voltcanary.common.events.alert.AlertRuleConditionType;
import com.voltcanary.common.events.alert.AlertRuleScopeType;
import com.voltcanary.common.events.alert.AlertRuleType;
import com.voltcanary.common.events.alert.AlertSeverity;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record AlertRuleResponse(
    UUID id,
    UUID accountId,
    String name,
    String description,
    AlertRuleType ruleType,
    boolean enabled,
    AlertRuleScopeType scopeType,
    UUID scopeId,
    String deviceType,
    String metric,
    AlertRuleConditionType conditionType,
    BigDecimal threshold,
    String thresholdUnit,
    BigDecimal baselineMultiplier,
    Integer minPoints,
    AlertSeverity severity,
    int cooldownSeconds,
    int deduplicationWindowSeconds,
    List<UUID> notificationChannelIds,
    Map<String, Object> config,
    int version,
    Instant createdAt,
    Instant updatedAt
) {}
