package com.voltcanary.alert.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.alert.domain.AlertRule;
import com.voltcanary.alert.domain.AlertRulePolicy;
import com.voltcanary.alert.domain.AlertRuleScopeType;
import com.voltcanary.alert.dto.CreateAlertRuleRequest;
import com.voltcanary.alert.dto.UpdateAlertRuleRequest;
import com.voltcanary.common.events.alert.AlertRuleConditionType;
import com.voltcanary.common.events.analytics.ThresholdWindowEvent;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
class AlertRuleDefinition {

    private static final TypeReference<List<UUID>> UUID_LIST_TYPE = new TypeReference<>() {};
    private static final TypeReference<Map<String, Object>> CONFIG_TYPE = new TypeReference<>() {};

    private final ObjectMapper objectMapper;

    void applyCreate(AlertRule rule, CreateAlertRuleRequest request) {
        if (request == null) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Alert rule request is required"
            );
        }
        rule.setName(nonBlank(request.name(), "name", AlertRulePolicy.MAX_NAME_LENGTH));
        rule.setDescription(
            optionalText(request.description(), AlertRulePolicy.MAX_DESCRIPTION_LENGTH)
        );
        rule.setRuleType(required(request.ruleType(), "ruleType"));
        rule.setEnabled(request.enabled() == null || request.enabled());
        rule.setScopeType(
            request.scopeType() == null ? AlertRuleScopeType.FLEET : request.scopeType()
        );
        rule.setScopeId(request.scopeId());
        rule.setDeviceType(
            optionalText(request.deviceType(), AlertRulePolicy.MAX_DEVICE_TYPE_LENGTH)
        );
        rule.setMetric(nonBlank(request.metric(), "metric", AlertRulePolicy.MAX_METRIC_LENGTH));
        rule.setConditionType(required(request.conditionType(), "conditionType"));
        rule.setThreshold(request.threshold());
        rule.setThresholdUnit(
            optionalText(request.thresholdUnit(), AlertRulePolicy.MAX_UNIT_LENGTH)
        );
        rule.setBaselineMultiplier(request.baselineMultiplier());
        rule.setMinPoints(request.minPoints());
        rule.setSeverity(required(request.severity(), "severity"));
        rule.setCooldownSeconds(
            normalizedPositive(
                request.cooldownSeconds(),
                AlertRulePolicy.DEFAULT_COOLDOWN_SECONDS,
                "cooldownSeconds"
            )
        );
        rule.setDeduplicationWindowSeconds(
            normalizedPositive(
                request.deduplicationWindowSeconds(),
                AlertRulePolicy.DEFAULT_DEDUPLICATION_WINDOW_SECONDS,
                "deduplicationWindowSeconds"
            )
        );
        rule.setNotificationChannelIdsJson(
            writeValue(
                request.notificationChannelIds() == null
                    ? List.of()
                    : request.notificationChannelIds()
            )
        );
        rule.setConfigJson(writeValue(request.config() == null ? Map.of() : request.config()));
        validate(rule);
    }

    void applyUpdate(AlertRule rule, UpdateAlertRuleRequest request) {
        if (request == null) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Alert rule request is required"
            );
        }
        if (request.name() != null) {
            rule.setName(nonBlank(request.name(), "name", AlertRulePolicy.MAX_NAME_LENGTH));
        }
        if (request.description() != null) {
            rule.setDescription(
                optionalText(request.description(), AlertRulePolicy.MAX_DESCRIPTION_LENGTH)
            );
        }
        if (request.ruleType() != null) {
            rule.setRuleType(required(request.ruleType(), "ruleType"));
        }
        if (request.enabled() != null) {
            rule.setEnabled(request.enabled());
        }
        if (request.scopeType() != null) {
            rule.setScopeType(request.scopeType());
        }
        if (request.scopeId() != null || rule.getScopeType() == AlertRuleScopeType.FLEET) {
            rule.setScopeId(request.scopeId());
        }
        if (request.deviceType() != null) {
            rule.setDeviceType(
                optionalText(request.deviceType(), AlertRulePolicy.MAX_DEVICE_TYPE_LENGTH)
            );
        }
        if (request.metric() != null) {
            rule.setMetric(nonBlank(request.metric(), "metric", AlertRulePolicy.MAX_METRIC_LENGTH));
        }
        if (request.conditionType() != null) {
            rule.setConditionType(required(request.conditionType(), "conditionType"));
        }
        if (request.threshold() != null) {
            rule.setThreshold(request.threshold());
        }
        if (request.thresholdUnit() != null) {
            rule.setThresholdUnit(
                optionalText(request.thresholdUnit(), AlertRulePolicy.MAX_UNIT_LENGTH)
            );
        }
        if (request.baselineMultiplier() != null) {
            rule.setBaselineMultiplier(request.baselineMultiplier());
        }
        if (request.minPoints() != null) {
            rule.setMinPoints(request.minPoints());
        }
        if (request.severity() != null) {
            rule.setSeverity(required(request.severity(), "severity"));
        }
        if (request.cooldownSeconds() != null) {
            rule.setCooldownSeconds(
                normalizedPositive(
                    request.cooldownSeconds(),
                    AlertRulePolicy.DEFAULT_COOLDOWN_SECONDS,
                    "cooldownSeconds"
                )
            );
        }
        if (request.deduplicationWindowSeconds() != null) {
            rule.setDeduplicationWindowSeconds(
                normalizedPositive(
                    request.deduplicationWindowSeconds(),
                    AlertRulePolicy.DEFAULT_DEDUPLICATION_WINDOW_SECONDS,
                    "deduplicationWindowSeconds"
                )
            );
        }
        if (request.notificationChannelIds() != null) {
            rule.setNotificationChannelIdsJson(writeValue(request.notificationChannelIds()));
        }
        if (request.config() != null) {
            rule.setConfigJson(writeValue(request.config()));
        }
        validate(rule);
    }

    void validate(AlertRule rule) {
        var config = readConfig(rule.getConfigJson());
        var recovery = config.get(com.voltcanary.common.events.analytics.ThresholdWindowEvent.AUTO_RECOVERY);
        if (recovery != null && !(recovery instanceof Boolean)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (Boolean.TRUE.equals(recovery) && (
            rule.getScopeType() != AlertRuleScopeType.DEVICE ||
            rule.getRuleType() != com.voltcanary.common.events.alert.AlertRuleType.THRESHOLD ||
            config.containsKey("variable") ||
            (rule.getConditionType() != AlertRuleConditionType.ABOVE_THRESHOLD &&
                rule.getConditionType() != AlertRuleConditionType.BELOW_THRESHOLD)
        )) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        requireOpeningDelay(config, Boolean.TRUE.equals(recovery));
        if (
            (rule.getScopeType() == AlertRuleScopeType.DEVICE ||
                rule.getScopeType() == AlertRuleScopeType.LOCATION) &&
            rule.getScopeId() == null
        ) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                rule.getScopeType().name().toLowerCase(Locale.ROOT) + " scope requires scopeId"
            );
        }
        if (
            rule.getScopeType() == AlertRuleScopeType.DEVICE_TYPE &&
            (rule.getDeviceType() == null || rule.getDeviceType().isBlank())
        ) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "device type scope requires deviceType"
            );
        }
        if (
            java.util.EnumSet.of(
                AlertRuleConditionType.ABOVE_THRESHOLD,
                AlertRuleConditionType.BELOW_THRESHOLD
            ).contains(rule.getConditionType()) &&
            rule.getThreshold() == null
        ) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "threshold is required for " + rule.getConditionType()
            );
        }
        if (
            rule.getConditionType() == AlertRuleConditionType.BASELINE_MULTIPLIER &&
            rule.getBaselineMultiplier() == null
        ) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "baselineMultiplier is required for baseline multiplier rules"
            );
        }
        if (
            java.util.EnumSet.of(
                AlertRuleConditionType.GROWTH_RATE,
                AlertRuleConditionType.LONG_HIGH_RUN
            ).contains(rule.getConditionType()) &&
            rule.getMinPoints() == null
        ) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "minPoints is required for " + rule.getConditionType()
            );
        }
    }

    /** Only recovering threshold rules are evaluated reading by reading, so only they can wait. */
    private void requireOpeningDelay(Map<String, Object> config, boolean recovers) {
        var delay = config.get(ThresholdWindowEvent.OPENING_DELAY_SECONDS);
        if (delay == null) return;
        if (
            !(delay instanceof Integer seconds) ||
            seconds < 0 ||
            seconds > ThresholdWindowEvent.MAX_OPENING_DELAY_SECONDS ||
            (seconds > 0 && !recovers)
        ) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "openingDelaySeconds is invalid");
    }

    String nonBlank(String value, String field, int maxLength) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + " is required");
        }
        if (trimmed.length() > maxLength) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + " is too long");
        }
        return trimmed;
    }

    String optionalText(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > maxLength) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "value is too long");
        }
        return trimmed;
    }

    private <T> T required(T value, String field) {
        if (value == null) throw new ResponseStatusException(
            HttpStatus.BAD_REQUEST,
            field + " is required"
        );
        return value;
    }

    int normalizedPositive(Integer value, int defaultValue, String field) {
        int normalized = value == null ? defaultValue : value;
        if (normalized < AlertRulePolicy.MIN_INTERVAL_SECONDS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + " must be positive");
        }
        return normalized;
    }

    String writeValue(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Invalid alert rule JSON field",
                exception
            );
        }
    }

    List<UUID> readNotificationChannelIds(String value) {
        try {
            return objectMapper.readValue(
                value == null || value.isBlank() ? "[]" : value,
                UUID_LIST_TYPE
            );
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(
                "Stored notification channel ids are invalid",
                exception
            );
        }
    }

    Map<String, Object> readConfig(String value) {
        try {
            return objectMapper.readValue(
                value == null || value.isBlank() ? "{}" : value,
                CONFIG_TYPE
            );
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Stored alert rule config is invalid", exception);
        }
    }

    String normalizeMetric(String value) {
        return value == null ||
            value.isBlank() ||
            AlertRulePolicy.ALL_FILTER.equalsIgnoreCase(value)
            ? null
            : value.trim();
    }
}
