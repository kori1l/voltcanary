package com.voltcanary.alert.dto;

import com.voltcanary.common.events.alert.AlertRuleConditionType;
import com.voltcanary.common.events.alert.AlertRuleScopeType;
import com.voltcanary.common.events.alert.AlertRuleType;
import com.voltcanary.common.events.alert.AlertSeverity;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record UpdateAlertRuleRequest(
    String name,
    String description,
    AlertRuleType ruleType,
    Boolean enabled,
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
    Integer cooldownSeconds,
    Integer deduplicationWindowSeconds,
    List<UUID> notificationChannelIds,
    Map<String, Object> config,
    /** The version that the editor reviewed. Without it the current rule is changed. */
    Integer expectedVersion
) {}
