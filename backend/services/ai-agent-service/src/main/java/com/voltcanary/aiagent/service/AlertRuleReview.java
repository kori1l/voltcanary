package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.i18n.AlertMessages;
import com.voltcanary.aiagent.orchestration.plan.DeviceReviewBlocked;
import com.voltcanary.aiagent.orchestration.plan.DeviceReviewBlocked.Reason;
import com.voltcanary.common.events.alert.AlertRuleConditionType;
import com.voltcanary.common.events.alert.AlertRuleType;
import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.events.analytics.ThresholdWindowEvent;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Fixes every fact of a new rule before approval, so nothing is chosen after confirmation. */
final class AlertRuleReview {

    static final String ALL_CHANNELS = "allNotificationChannels";
    static final String CHANNEL_IDS = "notificationChannelIds";
    private static final String SEVERITY = "severity";
    /** The owner requires a severity; a user who named none gets an ordinary warning. */
    private static final AlertSeverity DEFAULT_SEVERITY = AlertSeverity.WARNING;
    private static final String LINE = "\n";
    private static final String NAME_SEPARATOR = ", ";
    private static final String DEGREE_SIGN = "\u00b0";
    static final Set<AlertRuleConditionType> LIMITS = EnumSet.of(
        AlertRuleConditionType.ABOVE_THRESHOLD,
        AlertRuleConditionType.BELOW_THRESHOLD
    );

    /** Facts read from the owners. An offline device has a name but no metrics yet. */
    record Facts(
        String deviceName,
        List<Map<String, String>> metrics,
        List<AlertRecipients.Recipient> channels
    ) {}

    record Reviewed(Map<String, Object> payload, String text) {}

    private AlertRuleReview() {}

    static Reviewed prepare(Map<String, Object> proposed, Facts facts) {
        var payload = new LinkedHashMap<>(proposed);
        payload.values().removeIf(Objects::isNull);
        var condition = AlertRuleConditionType.valueOf(payload.get("conditionType").toString());
        boolean limit = LIMITS.contains(condition);
        if (limit && !(payload.get("threshold") instanceof Number)) {
            throw blocked(Reason.RULE_THRESHOLD_REQUIRED, "");
        }
        boolean unitChecked = checkMetric(payload, facts, limit);
        var recipients = recipients(payload, facts.channels());
        payload.remove(ALL_CHANNELS);
        payload.put(
            CHANNEL_IDS,
            recipients
                .stream()
                .map(recipient -> recipient.id().toString())
                .toList()
        );
        payload.putIfAbsent(SEVERITY, DEFAULT_SEVERITY.name());
        boolean canRecover =
            limit &&
            facts.deviceName() != null &&
            AlertRuleType.THRESHOLD.name().equals(payload.get("ruleType"));
        Object requestedRecovery = payload.remove(ThresholdWindowEvent.AUTO_RECOVERY);
        long delay =
            payload.remove(ThresholdWindowEvent.OPENING_DELAY_SECONDS) instanceof Number seconds
                ? seconds.longValue()
                : 0;
        // The owner delays only rules that recover, so a delay brings recovery and the review says so.
        boolean recovers = canRecover && (delay > 0 || !Boolean.FALSE.equals(requestedRecovery));
        if (!recovers && (delay > 0 || Boolean.TRUE.equals(requestedRecovery))) {
            throw blocked(Reason.RULE_RECOVERY_UNAVAILABLE, "");
        }
        if (recovers) {
            payload.put(
                "config",
                Map.of(
                    ThresholdWindowEvent.AUTO_RECOVERY,
                    true,
                    ThresholdWindowEvent.OPENING_DELAY_SECONDS,
                    Math.toIntExact(delay)
                )
            );
        }
        return new Reviewed(
            Map.copyOf(payload),
            text(payload, facts, condition, limit, unitChecked, recovers, delay, recipients)
        );
    }

    /** A limit is compared with stored values as they are, so its unit must be the metric's own. */
    static boolean checkMetric(Map<String, Object> payload, Facts facts, boolean limit) {
        if (facts.metrics().isEmpty()) {
            return false;
        }
        String metric = payload.get("metric").toString();
        var stored = facts
            .metrics()
            .stream()
            .filter(choice -> metric.equals(choice.get("name")))
            .findFirst()
            .orElseThrow(() ->
                blocked(
                    Reason.RULE_METRIC_UNAVAILABLE,
                    String.join(
                        NAME_SEPARATOR,
                        facts
                            .metrics()
                            .stream()
                            .map(choice -> choice.get("name"))
                            .toList()
                    )
                )
            );
        String unit = stored.get("unit");
        if (!limit || unit.isBlank()) {
            return false;
        }
        Object stated = payload.get("thresholdUnit");
        if (stated != null && !plain(stated.toString()).equals(plain(unit))) {
            throw blocked(Reason.RULE_UNIT_MISMATCH, unit);
        }
        payload.put("thresholdUnit", unit);
        return true;
    }

    private static String plain(String unit) {
        return unit.replace(DEGREE_SIGN, "").trim();
    }

    static List<AlertRecipients.Recipient> recipients(
        Map<String, Object> payload,
        List<AlertRecipients.Recipient> channels
    ) {
        var enabled = channels.stream().filter(AlertRecipients.Recipient::enabled).toList();
        if (Boolean.TRUE.equals(payload.get(ALL_CHANNELS)) || channels.isEmpty()) {
            return enabled;
        }
        var requested = new LinkedHashSet<UUID>();
        if (payload.get(CHANNEL_IDS) instanceof List<?> ids) {
            ids.forEach(id -> requested.add(UUID.fromString(id.toString())));
        }
        var selected = channels
            .stream()
            .filter(channel -> requested.contains(channel.id()))
            .toList();
        if (requested.isEmpty() || selected.size() != requested.size()) {
            throw blocked(Reason.RULE_RECIPIENTS_REQUIRED, names(enabled));
        }
        var disabled = selected
            .stream()
            .filter(channel -> !channel.enabled())
            .toList();
        if (!disabled.isEmpty()) {
            throw blocked(Reason.RULE_RECIPIENT_DISABLED, names(disabled));
        }
        return selected;
    }

    private static String text(
        Map<String, Object> payload,
        Facts facts,
        AlertRuleConditionType condition,
        boolean limit,
        boolean unitChecked,
        boolean recovers,
        long delay,
        List<AlertRecipients.Recipient> recipients
    ) {
        var lines = new ArrayList<String>();
        lines.add(
            facts.deviceName() == null
                ? AlertMessages.RULE_REVIEW_ALL_DEVICES.text()
                : AlertMessages.RULE_REVIEW_DEVICE.text().formatted(facts.deviceName())
        );
        if (limit) {
            var message =
                condition == AlertRuleConditionType.ABOVE_THRESHOLD
                    ? AlertMessages.RULE_REVIEW_ABOVE
                    : AlertMessages.RULE_REVIEW_BELOW;
            lines.add(
                message
                    .text()
                    .formatted(
                        payload.get("metric"),
                        payload.get("threshold"),
                        payload.getOrDefault("thresholdUnit", "")
                    )
            );
            if (!unitChecked) {
                lines.add(AlertMessages.RULE_REVIEW_UNIT_UNCHECKED.text());
            }
        } else {
            lines.add(
                AlertMessages.RULE_REVIEW_CONDITION.text().formatted(
                    payload.get("metric"),
                    condition
                )
            );
        }
        lines.add(
            AlertMessages.RULE_REVIEW_SEVERITY.text().formatted(
                AlertWording.severity(AlertSeverity.valueOf(payload.get(SEVERITY).toString()))
            )
        );
        lines.add(
            delay == 0
                ? AlertMessages.RULE_REVIEW_NO_DELAY.text()
                : AlertMessages.RULE_REVIEW_DELAY.text().formatted(delay)
        );
        lines.add(
            recovers
                ? AlertMessages.RULE_REVIEW_RECOVERS.text()
                : AlertMessages.RULE_REVIEW_MANUAL_CLOSE.text()
        );
        lines.add(
            recipients.isEmpty()
                ? AlertMessages.RULE_REVIEW_NO_RECIPIENTS.text()
                : AlertMessages.RULE_REVIEW_RECIPIENTS.text().formatted(names(recipients))
        );
        return String.join(LINE, lines);
    }

    static String names(List<AlertRecipients.Recipient> recipients) {
        return String.join(
            NAME_SEPARATOR,
            recipients.stream().map(AlertRecipients.Recipient::name).toList()
        );
    }

    private static DeviceReviewBlocked blocked(Reason reason, String detail) {
        return new DeviceReviewBlocked(reason, List.of(), detail);
    }
}
