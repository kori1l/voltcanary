package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.i18n.AlertMessages;
import com.voltcanary.aiagent.orchestration.plan.DeviceReviewBlocked;
import com.voltcanary.aiagent.orchestration.plan.DeviceReviewBlocked.Reason;
import com.voltcanary.aiagent.port.AlertReads.Rule;
import com.voltcanary.common.events.alert.AlertRuleConditionType;
import com.voltcanary.common.events.alert.AlertRuleScopeType;
import com.voltcanary.common.events.alert.AlertRuleType;
import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.events.analytics.ThresholdWindowEvent;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Compares a requested rule change with the stored rule and keeps only what really differs. */
final class AlertRuleChangeReview {

    private static final String VARIABLE = "variable";

    private final Rule rule;
    private final Map<String, Object> requested;
    private final AlertRuleReview.Facts facts;
    private final Map<String, Object> changes = new LinkedHashMap<>();
    private final List<String> text = new ArrayList<>();

    private AlertRuleChangeReview(
        Rule rule,
        Map<String, Object> requested,
        AlertRuleReview.Facts facts
    ) {
        this.rule = rule;
        this.requested = new LinkedHashMap<>(requested);
        this.requested.values().removeIf(Objects::isNull);
        this.facts = facts;
    }

    /** The facts name the device of a device rule; for a wider rule there is no single one. */
    static AlertRuleReview.Reviewed prepare(
        Rule rule,
        Map<String, Object> requested,
        AlertRuleReview.Facts facts,
        String scope,
        long openAlerts
    ) {
        if (rule.config().containsKey(VARIABLE)) {
            throw blocked(Reason.RULE_EDITOR_REQUIRED, rule.name());
        }
        var review = new AlertRuleChangeReview(rule, requested, facts);
        review.text.add(AlertMessages.RULE_CHANGE_TITLE.text().formatted(rule.name(), scope));
        review.name();
        review.enabled();
        review.condition();
        review.severity();
        review.recovery();
        review.recipients();
        if (review.changes.isEmpty()) {
            throw blocked(Reason.RULE_ALREADY_SET, rule.name());
        }
        review.text.add(AlertMessages.RULE_CHANGE_OTHERS_KEPT.text());
        if (openAlerts > 0 && AlertWording.recovers(rule)) {
            review.text.add(AlertMessages.RULE_CHANGE_OPEN_ALERTS.text().formatted(openAlerts));
        }
        review.changes.put(AlertChoices.RULE_ID, rule.id().toString());
        review.changes.put(AlertActions.EXPECTED_VERSION, rule.version());
        return new AlertRuleReview.Reviewed(
            Map.copyOf(review.changes),
            String.join(AlertWording.LINE, review.text)
        );
    }

    private void name() {
        if (requested.get("name") instanceof String name && !name.equals(rule.name())) {
            change("name", name, AlertMessages.RULE_FIELD_NAME, rule.name(), name);
        }
    }

    private void enabled() {
        if (requested.get("enabled") instanceof Boolean enabled && enabled != rule.enabled()) {
            change(
                "enabled",
                enabled,
                AlertMessages.RULE_FIELD_ENABLED,
                AlertWording.yesNo(rule.enabled()),
                AlertWording.yesNo(enabled)
            );
        }
    }

    /** Metric, direction, limit and unit mean something only together, so they are shown together. */
    private void condition() {
        var wanted = new LinkedHashMap<String, Object>();
        wanted.put("metric", requested.getOrDefault("metric", rule.metric()));
        wanted.put("threshold", requested.getOrDefault("threshold", rule.threshold()));
        wanted.put("thresholdUnit", requested.getOrDefault("thresholdUnit", rule.thresholdUnit()));
        wanted.values().removeIf(Objects::isNull);
        var type = requested.containsKey("conditionType")
            ? AlertRuleConditionType.valueOf(requested.get("conditionType").toString())
            : rule.conditionType();
        boolean limit = AlertRuleReview.LIMITS.contains(type);
        boolean metricChanged = !wanted.get("metric").equals(rule.metric());
        if (metricChanged && limit && !requested.containsKey("threshold")) {
            throw blocked(Reason.RULE_THRESHOLD_REQUIRED, "");
        }
        if (limit && !(wanted.get("threshold") instanceof Number)) {
            throw blocked(Reason.RULE_THRESHOLD_REQUIRED, "");
        }
        if (metricChanged && !requested.containsKey("thresholdUnit")) {
            wanted.remove("thresholdUnit");
        }
        boolean limitChanged =
            limit && !sameNumber(rule.threshold(), (Number) wanted.get("threshold"));
        boolean unitRequested =
            requested.containsKey("thresholdUnit") &&
            !requested.get("thresholdUnit").equals(rule.thresholdUnit());
        if (!metricChanged && !limitChanged && !unitRequested && type == rule.conditionType()) {
            return;
        }
        AlertRuleReview.checkMetric(wanted, facts, limit);
        var after = new Rule(
            rule.id(),
            rule.name(),
            rule.ruleType(),
            rule.enabled(),
            rule.scopeType(),
            rule.scopeId(),
            wanted.get("metric").toString(),
            type,
            limit ? new BigDecimal(wanted.get("threshold").toString()) : rule.threshold(),
            (String) wanted.get("thresholdUnit"),
            rule.severity(),
            rule.notificationChannelIds(),
            rule.config(),
            rule.version(),
            rule.updatedAt()
        );
        String before = AlertWording.condition(rule);
        if (before.equals(AlertWording.condition(after))) {
            return;
        }
        putChanged("metric", after.metric(), rule.metric());
        putChanged("conditionType", type.name(), rule.conditionType().name());
        if (limitChanged) {
            changes.put("threshold", wanted.get("threshold"));
        }
        putChanged("thresholdUnit", after.thresholdUnit(), rule.thresholdUnit());
        show(AlertMessages.RULE_FIELD_CONDITION, before, AlertWording.condition(after));
    }

    private void severity() {
        if (requested.get("severity") == null) {
            return;
        }
        var severity = AlertSeverity.valueOf(requested.get("severity").toString());
        if (severity != rule.severity()) {
            change(
                "severity",
                severity.name(),
                AlertMessages.RULE_FIELD_SEVERITY,
                AlertWording.severity(rule.severity()),
                AlertWording.severity(severity)
            );
        }
    }

    /**
     * The owner delays only rules that recover. A requested delay therefore turns recovery on, and
     * turning recovery off alone removes the delay. The review shows both changes.
     */
    private void recovery() {
        long delayBefore = AlertWording.openingDelay(rule);
        boolean recoversBefore = AlertWording.recovers(rule);
        long delay =
            requested.get(ThresholdWindowEvent.OPENING_DELAY_SECONDS) instanceof Number seconds
                ? seconds.longValue()
                : delayBefore;
        boolean delayRequested =
            requested.get(ThresholdWindowEvent.OPENING_DELAY_SECONDS) != null && delay > 0;
        boolean recovers =
            delayRequested ||
            (requested.get(ThresholdWindowEvent.AUTO_RECOVERY) instanceof Boolean wanted
                ? wanted
                : recoversBefore || delay > 0);
        if (!recovers) {
            delay = 0;
        }
        var type = AlertRuleConditionType.valueOf(
            changes.getOrDefault("conditionType", rule.conditionType().name()).toString()
        );
        if (
            recovers &&
            (rule.scopeType() != AlertRuleScopeType.DEVICE ||
                rule.ruleType() != AlertRuleType.THRESHOLD ||
                !AlertRuleReview.LIMITS.contains(type))
        ) {
            throw blocked(Reason.RULE_CHANGE_RECOVERY_UNAVAILABLE, rule.name());
        }
        if (delay == delayBefore && recovers == recoversBefore) {
            return;
        }
        // The owner replaces the whole object, so settings unknown here are sent back unchanged.
        var config = new LinkedHashMap<>(rule.config());
        config.put(ThresholdWindowEvent.AUTO_RECOVERY, recovers);
        config.put(ThresholdWindowEvent.OPENING_DELAY_SECONDS, Math.toIntExact(delay));
        changes.put("config", config);
        if (delay != delayBefore) {
            show(
                AlertMessages.RULE_FIELD_DELAY,
                AlertWording.delay(delayBefore),
                AlertWording.delay(delay)
            );
        }
        if (recovers != recoversBefore) {
            show(
                AlertMessages.RULE_FIELD_RECOVERY,
                AlertWording.yesNo(recoversBefore),
                AlertWording.yesNo(recovers)
            );
        }
    }

    private void recipients() {
        boolean everyone = Boolean.TRUE.equals(requested.get(AlertRuleReview.ALL_CHANNELS));
        boolean named =
            requested.get(AlertRuleReview.CHANNEL_IDS) instanceof List<?> ids && !ids.isEmpty();
        if ((!everyone && !named) || (everyone && rule.notificationChannelIds().isEmpty())) {
            return;
        }
        var selected = AlertRuleReview.recipients(requested, facts.channels())
            .stream()
            .map(AlertRecipients.Recipient::id)
            .toList();
        if (selected.isEmpty() || sameItems(selected, rule.notificationChannelIds())) {
            return;
        }
        change(
            AlertRuleReview.CHANNEL_IDS,
            selected.stream().map(UUID::toString).toList(),
            AlertMessages.RULE_FIELD_RECIPIENTS,
            AlertWording.recipients(rule, facts.channels()),
            AlertRuleReview.names(
                facts
                    .channels()
                    .stream()
                    .filter(channel -> selected.contains(channel.id()))
                    .toList()
            )
        );
    }

    private static boolean sameItems(List<UUID> first, List<UUID> second) {
        return first.size() == second.size() && first.containsAll(second);
    }

    private static boolean sameNumber(BigDecimal stored, Number wanted) {
        return stored != null && stored.compareTo(new BigDecimal(wanted.toString())) == 0;
    }

    private void putChanged(String field, String after, String before) {
        if (after != null && !after.equals(before)) {
            changes.put(field, after);
        }
    }

    private void change(
        String field,
        Object value,
        AlertMessages label,
        String before,
        String after
    ) {
        changes.put(field, value);
        show(label, before, after);
    }

    private void show(AlertMessages label, String before, String after) {
        text.add(AlertMessages.RULE_CHANGE_LINE.text().formatted(label.text(), before, after));
    }

    private static DeviceReviewBlocked blocked(Reason reason, String detail) {
        return new DeviceReviewBlocked(reason, List.of(), detail);
    }
}
