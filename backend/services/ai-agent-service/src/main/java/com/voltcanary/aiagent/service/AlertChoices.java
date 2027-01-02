package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.port.AlertDestinationReads;
import com.voltcanary.aiagent.port.AlertReads;
import com.voltcanary.aiagent.port.AlertReads.Alert;
import com.voltcanary.aiagent.port.AlertReads.Filter;
import com.voltcanary.aiagent.port.AlertReads.Rule;
import com.voltcanary.aiagent.port.PrimaryDeviceReads;
import com.voltcanary.common.events.alert.AlertStatus;
import com.voltcanary.common.events.analytics.ThresholdWindowEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;

/** Real alerts and rules that a step may act on. The model chooses by name, device and time. */
@RequiredArgsConstructor
public final class AlertChoices {

    static final String ALERT_ID = "alertId";
    static final String RULE_ID = "ruleId";
    static final String ALERTS = "alertChoices";
    static final String RULES = "alertRuleChoices";
    private static final String MORE_EXIST = "moreChoicesExist";
    private static final int MAX_ALERTS = 20;
    private static final int MAX_RULES = 30;
    private static final Set<AgentTool> ALERT_ACTIONS = EnumSet.of(
        AgentTool.ACKNOWLEDGE_ALERT,
        AgentTool.RESOLVE_ALERT
    );

    private final AlertReads alerts;
    private final AlertDestinationReads destinations;
    private final PrimaryDeviceReads devices;

    private record Found<T>(List<T> items, boolean more) {}

    static boolean needed(AgentTool tool) {
        return choosesAlert(tool) || tool == AgentTool.UPDATE_ALERT_RULE;
    }

    static String selection(AgentTool tool) {
        return choosesAlert(tool) ? ALERT_ID : RULE_ID;
    }

    private static boolean choosesAlert(AgentTool tool) {
        return ALERT_ACTIONS.contains(tool) || tool == AgentTool.EXPLAIN_ALERT;
    }

    /** The command may name only a record from the list that the model has seen. */
    static void require(AgentTool tool, Map<String, Object> payload, Map<String, Object> context) {
        String field = selection(tool);
        Object selected = payload.get(field);
        String key = choosesAlert(tool) ? ALERTS : RULES;
        boolean offered =
            selected != null &&
            context.get(key) instanceof List<?> choices &&
            choices
                .stream()
                .anyMatch(
                    choice ->
                        choice instanceof Map<?, ?> item &&
                        selected.toString().equals(item.get(field))
                );
        if (!offered) {
            throw new IllegalArgumentException(
                "ALERT_CHOICE_REQUIRED: copy " +
                    field +
                    " from workflow.context " +
                    key +
                    ". Ask when several entries match; load workflow.context with deviceIds when moreChoicesExist is true."
            );
        }
    }

    /** Devices narrow the list only when the step asked for them, never because one is open in the console. */
    Map<String, Object> load(
        AgentTool tool,
        Collection<UUID> narrowedTo,
        Object selected,
        String authorization
    ) {
        var names = new AlertDeviceNames(devices, authorization);
        UUID chosen = selected == null ? null : UUID.fromString(selected.toString());
        if (choosesAlert(tool)) {
            var found = alerts(tool, narrowedTo, chosen, authorization);
            return Map.of(
                ALERTS,
                found
                    .items()
                    .stream()
                    .map(alert -> describe(alert, names))
                    .toList(),
                MORE_EXIST,
                found.more()
            );
        }
        var channels = AlertRecipients.read(destinations.channels(authorization));
        var found = rules(narrowedTo, chosen, authorization);
        return Map.of(
            RULES,
            found
                .items()
                .stream()
                .map(rule -> describe(rule, channels, names))
                .toList(),
            AlertRecipients.CONTEXT_KEY,
            AlertRecipients.choices(channels),
            MORE_EXIST,
            found.more()
        );
    }

    private Found<Alert> alerts(
        AgentTool tool,
        Collection<UUID> narrowedTo,
        UUID chosen,
        String authorization
    ) {
        var selection = ALERT_ACTIONS.contains(tool) ? AlertSelection.CURRENT : AlertSelection.ALL;
        var found = new ArrayList<Alert>();
        long total = 0;
        for (UUID device : narrowedTo.isEmpty() ? everyDevice() : List.copyOf(narrowedTo)) {
            for (AlertStatus status : selection.statuses()) {
                var page = alerts.alerts(
                    new Filter(device, null, status, null, null, null),
                    MAX_ALERTS,
                    authorization
                );
                total += page.totalElements();
                found.addAll(page.content());
            }
        }
        // Closed alerts are the most numerous, so they never push out one that is still current.
        found.sort(
            Comparator.comparing(
                (Alert alert) -> alert.status() == AlertStatus.RESOLVED
            ).thenComparing(Alert::createdAt, Comparator.reverseOrder())
        );
        var listed = new ArrayList<>(found.stream().limit(MAX_ALERTS).toList());
        if (chosen != null && listed.stream().map(Alert::id).noneMatch(chosen::equals)) {
            listed.add(alerts.alert(chosen, authorization));
        }
        return new Found<>(listed, total > MAX_ALERTS);
    }

    private static List<UUID> everyDevice() {
        return Stream.of((UUID) null).toList();
    }

    private Found<Rule> rules(Collection<UUID> narrowedTo, UUID chosen, String authorization) {
        var found = narrowedTo.isEmpty()
            ? alerts.rules(null, MAX_RULES + 1, authorization)
            : narrowedTo
                  .stream()
                  .flatMap(device -> deviceRules(alerts, device, null, authorization).stream())
                  .distinct()
                  .toList();
        var listed = new ArrayList<>(found.stream().limit(MAX_RULES).toList());
        if (chosen != null && listed.stream().map(Rule::id).noneMatch(chosen::equals)) {
            listed.add(alerts.rule(chosen, authorization));
        }
        return new Found<>(listed, found.size() > MAX_RULES);
    }

    /**
     * The owner resolves which enabled rules watch a device. A disabled rule watches nothing, so only
     * the ones made for this very device are added.
     */
    static List<Rule> deviceRules(
        AlertReads alerts,
        UUID device,
        Boolean enabled,
        String authorization
    ) {
        var found = new ArrayList<Rule>();
        if (!Boolean.FALSE.equals(enabled)) {
            found.addAll(alerts.effectiveRules(device, authorization));
        }
        if (!Boolean.TRUE.equals(enabled)) {
            alerts
                .rules(false, AlertAnswers.MAX_OWNER_RULES, authorization)
                .stream()
                .filter(rule -> device.equals(rule.scopeId()))
                .forEach(found::add);
        }
        return found;
    }

    private static Map<String, Object> describe(Alert alert, AlertDeviceNames names) {
        return Map.of(
            ALERT_ID,
            alert.id().toString(),
            "title",
            alert.title(),
            "device",
            names.name(alert.deviceId()),
            "severity",
            alert.severity().name(),
            "status",
            alert.status().name(),
            "openedAt",
            AlertWording.time(alert.createdAt())
        );
    }

    private static Map<String, Object> describe(
        Rule rule,
        List<AlertRecipients.Recipient> channels,
        AlertDeviceNames names
    ) {
        var choice = new LinkedHashMap<String, Object>();
        choice.put(RULE_ID, rule.id().toString());
        choice.put("name", rule.name());
        choice.put("enabled", rule.enabled());
        choice.put("appliesTo", AlertWording.scope(rule, names));
        choice.put("metric", rule.metric());
        choice.put("conditionType", rule.conditionType().name());
        choice.put("threshold", rule.threshold());
        choice.put("thresholdUnit", rule.thresholdUnit());
        choice.put("severity", rule.severity().name());
        choice.put(ThresholdWindowEvent.OPENING_DELAY_SECONDS, AlertWording.openingDelay(rule));
        choice.put(ThresholdWindowEvent.AUTO_RECOVERY, AlertWording.recovers(rule));
        choice.put("recipients", AlertWording.recipients(rule, channels));
        choice.values().removeIf(Objects::isNull);
        return Map.copyOf(choice);
    }
}
