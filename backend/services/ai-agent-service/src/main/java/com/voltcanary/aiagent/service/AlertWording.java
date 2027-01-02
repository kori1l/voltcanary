package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.i18n.AlertMessages;
import com.voltcanary.aiagent.port.AlertReads.Alert;
import com.voltcanary.aiagent.port.AlertReads.Rule;
import com.voltcanary.common.events.alert.AlertRuleConditionType;
import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.events.analytics.ThresholdWindowEvent;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;

/** The same facts are worded alike in lists, explanations and reviews. */
final class AlertWording {

    static final String LINE = "\n";
    static final String NAME_SEPARATOR = ", ";

    private AlertWording() {}

    static String severity(AlertSeverity severity) {
        return switch (severity) {
            case INFO -> AlertMessages.ALERT_SEVERITY_INFO.text();
            case WARNING -> AlertMessages.ALERT_SEVERITY_WARNING.text();
            case HIGH -> AlertMessages.ALERT_SEVERITY_HIGH.text();
            case CRITICAL -> AlertMessages.ALERT_SEVERITY_CRITICAL.text();
        };
    }

    static String lifecycle(Alert alert) {
        String opened = time(alert.createdAt());
        return switch (alert.status()) {
            case OPEN -> AlertMessages.ALERT_OPEN.text().formatted(opened);
            case ACKNOWLEDGED -> AlertMessages.ALERT_ACKNOWLEDGED.text().formatted(
                opened,
                time(alert.acknowledgedAt())
            );
            case RESOLVED -> AlertMessages.ALERT_RESOLVED.text().formatted(
                opened,
                time(alert.resolvedAt())
            );
        };
    }

    static String condition(Rule rule) {
        if (rule.threshold() == null || !AlertRuleReview.LIMITS.contains(rule.conditionType())) {
            return AlertMessages.ALERT_CONDITION_OTHER.text().formatted(
                rule.metric(),
                conditionType(rule.conditionType())
            );
        }
        return AlertMessages.ALERT_CONDITION_LIMIT.text()
            .formatted(
                rule.metric(),
                conditionType(rule.conditionType()),
                number(rule.threshold()),
                Objects.requireNonNullElse(rule.thresholdUnit(), "")
            )
            .strip();
    }

    static String conditionType(AlertRuleConditionType condition) {
        return switch (condition) {
            case ABOVE_THRESHOLD -> AlertMessages.ALERT_CONDITION_ABOVE.text();
            case BELOW_THRESHOLD -> AlertMessages.ALERT_CONDITION_BELOW.text();
            case BASELINE_MULTIPLIER -> AlertMessages.ALERT_CONDITION_BASELINE.text();
            case GROWTH_RATE -> AlertMessages.ALERT_CONDITION_GROWTH.text();
            case MISSING_TELEMETRY -> AlertMessages.ALERT_CONDITION_MISSING.text();
            case LONG_HIGH_RUN -> AlertMessages.ALERT_CONDITION_LONG_RUN.text();
        };
    }

    static String delay(long seconds) {
        return seconds == 0
            ? AlertMessages.ALERT_DELAY_NONE.text()
            : AlertMessages.ALERT_DELAY_SECONDS.text().formatted(seconds);
    }

    static String yesNo(boolean value) {
        return (value ? AlertMessages.ALERT_YES : AlertMessages.ALERT_NO).text();
    }

    static String scope(Rule rule, AlertDeviceNames names) {
        return switch (rule.scopeType()) {
            case DEVICE -> names.name(rule.scopeId());
            case FLEET -> AlertMessages.ALERT_SCOPE_ALL.text();
            case LOCATION -> AlertMessages.ALERT_SCOPE_LOCATION.text();
            case DEVICE_TYPE -> AlertMessages.ALERT_SCOPE_TYPE.text();
        };
    }

    /** A channel that no longer exists cannot be named, but it must not disappear silently. */
    static String recipients(Rule rule, List<AlertRecipients.Recipient> channels) {
        if (rule.notificationChannelIds().isEmpty()) {
            return AlertMessages.ALERT_RECIPIENTS_ALL.text();
        }
        return String.join(
            NAME_SEPARATOR,
            rule
                .notificationChannelIds()
                .stream()
                .map(id ->
                    channels
                        .stream()
                        .filter(channel -> channel.id().equals(id))
                        .map(AlertRecipients.Recipient::name)
                        .findFirst()
                        .orElseGet(AlertMessages.ALERT_CHANNEL_UNAVAILABLE::text)
                )
                .toList()
        );
    }

    static long openingDelay(Rule rule) {
        return rule.config().get(ThresholdWindowEvent.OPENING_DELAY_SECONDS) instanceof
            Number seconds
            ? seconds.longValue()
            : 0;
    }

    static boolean recovers(Rule rule) {
        return Boolean.TRUE.equals(rule.config().get(ThresholdWindowEvent.AUTO_RECOVERY));
    }

    static String number(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    static String time(Instant value) {
        return value == null
            ? AlertMessages.ALERT_TIME_UNKNOWN.text()
            : value.truncatedTo(ChronoUnit.SECONDS).toString();
    }
}
