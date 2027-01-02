package com.voltcanary.aiagent.port;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.voltcanary.common.events.alert.AlertRuleConditionType;
import com.voltcanary.common.events.alert.AlertRuleScopeType;
import com.voltcanary.common.events.alert.AlertRuleType;
import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.events.alert.AlertStatus;
import com.voltcanary.common.events.alert.NotificationAttemptStatus;
import com.voltcanary.common.events.alert.NotificationChannelType;
import com.voltcanary.common.events.alert.NotificationEventType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Alerts, their deliveries and the rules behind them, as far as the caller may see them. */
public interface AlertReads {
    /** A null part of the filter does not narrow the list. */
    record Filter(
        UUID deviceId,
        UUID ruleId,
        AlertStatus status,
        AlertSeverity severity,
        Instant from,
        Instant to
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Alert(
        UUID id,
        UUID deviceId,
        String ruleId,
        String title,
        AlertSeverity severity,
        AlertStatus status,
        Instant calculationWindowStart,
        Instant calculationWindowEnd,
        Instant createdAt,
        Instant acknowledgedAt,
        Instant resolvedAt,
        UUID resolvedBy,
        String resolutionReason
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Page(List<Alert> content, long totalElements) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Delivery(
        UUID channelId,
        NotificationChannelType channelType,
        NotificationEventType deliveryEventType,
        NotificationAttemptStatus status,
        Instant nextAttemptAt,
        Instant sentAt
    ) {}

    /** An empty list of channels means every enabled channel of the company. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Rule(
        UUID id,
        String name,
        AlertRuleType ruleType,
        boolean enabled,
        AlertRuleScopeType scopeType,
        UUID scopeId,
        String metric,
        AlertRuleConditionType conditionType,
        BigDecimal threshold,
        String thresholdUnit,
        AlertSeverity severity,
        List<UUID> notificationChannelIds,
        Map<String, Object> config,
        int version,
        Instant updatedAt
    ) {
        public Rule {
            notificationChannelIds =
                notificationChannelIds == null ? List.of() : List.copyOf(notificationChannelIds);
            config = config == null ? Map.of() : config;
        }
    }

    Page alerts(Filter filter, int size, String authorization);

    Alert alert(UUID alertId, String authorization);

    List<Delivery> deliveries(UUID alertId, String authorization);

    /** Newest changes first. A null state returns enabled and disabled rules. */
    List<Rule> rules(Boolean enabled, int size, String authorization);

    /** Enabled rules that watch this device, including those for all devices. */
    List<Rule> effectiveRules(UUID deviceId, String authorization);

    Rule rule(UUID ruleId, String authorization);
}
