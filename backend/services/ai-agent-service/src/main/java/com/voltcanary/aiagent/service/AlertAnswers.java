package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.i18n.AlertMessages;
import com.voltcanary.aiagent.port.AlertDestinationReads;
import com.voltcanary.aiagent.port.AlertReads;
import com.voltcanary.aiagent.port.AlertReads.Alert;
import com.voltcanary.aiagent.port.AlertReads.Filter;
import com.voltcanary.aiagent.port.AlertReads.Rule;
import com.voltcanary.aiagent.port.PrimaryDeviceReads;
import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.events.alert.AlertStatus;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Answers written by the server from owner records, so the model cannot add an alert or a state. */
@RequiredArgsConstructor
public final class AlertAnswers {

    /** The largest page that the rule owner returns. */
    static final int MAX_OWNER_RULES = 100;
    private static final int MAX_LISTED = 10;
    private static final String ALERTS_ROUTE = "/alerts";

    private final AlertReads alerts;
    private final AlertDestinationReads destinations;
    private final PrimaryDeviceReads devices;
    private final Clock clock;

    Map<String, Object> alerts(Map<String, Object> parameters, String authorization) {
        var selection =
            parameters.get("status") == null
                ? AlertSelection.CURRENT
                : AlertSelection.valueOf(parameters.get("status").toString());
        UUID device = device(parameters);
        var found = new ArrayList<Alert>();
        long total = 0;
        for (AlertStatus status : selection.statuses()) {
            var page = alerts.alerts(
                new Filter(
                    device,
                    null,
                    status,
                    parameters.get("severity") == null
                        ? null
                        : AlertSeverity.valueOf(parameters.get("severity").toString()),
                    instant(parameters.get("from")),
                    instant(parameters.get("to"))
                ),
                MAX_LISTED,
                authorization
            );
            total += page.totalElements();
            found.addAll(page.content());
        }
        var listed = found
            .stream()
            .sorted(Comparator.comparing(Alert::createdAt).reversed())
            .limit(MAX_LISTED)
            .toList();
        var names = new AlertDeviceNames(devices, authorization);
        var text = heading(device, names);
        text.add(summary(selection, total));
        for (var alert : listed) {
            text.add(
                AlertMessages.ALERT_LIST_ITEM.text().formatted(
                    listed.indexOf(alert) + 1,
                    alert.title(),
                    names.name(alert.deviceId()),
                    AlertWording.severity(alert.severity()),
                    AlertWording.lifecycle(alert)
                )
            );
        }
        if (total > listed.size()) {
            text.add(AlertMessages.ALERT_LIST_TRUNCATED.text().formatted(listed.size(), total));
        }
        return Map.of(
            "alerts",
            listed,
            "total",
            total,
            "summary",
            String.join(AlertWording.LINE, text),
            "route",
            ALERTS_ROUTE
        );
    }

    private String summary(AlertSelection selection, long total) {
        String checked = AlertWording.time(clock.instant());
        boolean current = selection == AlertSelection.CURRENT;
        if (total > 0) {
            var message = current
                ? AlertMessages.ALERT_LIST_CURRENT
                : AlertMessages.ALERT_LIST_FOUND;
            return message.text().formatted(total, checked);
        }
        var message = current
            ? AlertMessages.ALERT_LIST_NONE_CURRENT
            : AlertMessages.ALERT_LIST_NONE_FOUND;
        return message.text().formatted(checked);
    }

    Map<String, Object> rules(Map<String, Object> parameters, String authorization) {
        UUID device = device(parameters);
        Boolean enabled = (Boolean) parameters.get("enabled");
        var found =
            device == null
                ? alerts.rules(enabled, MAX_OWNER_RULES, authorization)
                : AlertChoices.deviceRules(alerts, device, enabled, authorization);
        var listed = found.stream().limit(MAX_LISTED).toList();
        var channels = AlertRecipients.read(destinations.channels(authorization));
        var names = new AlertDeviceNames(devices, authorization);
        var text = heading(device, names);
        String checked = AlertWording.time(clock.instant());
        text.add(
            found.isEmpty()
                ? AlertMessages.ALERT_RULES_NONE.text().formatted(checked)
                : AlertMessages.ALERT_RULES_FOUND.text().formatted(count(found), checked)
        );
        for (var rule : listed) {
            text.add(describe(listed.indexOf(rule) + 1, rule, channels, names));
        }
        if (found.size() > listed.size()) {
            text.add(
                AlertMessages.ALERT_LIST_TRUNCATED.text().formatted(listed.size(), count(found))
            );
        }
        return Map.of(
            "rules",
            listed,
            "total",
            found.size(),
            "summary",
            String.join(AlertWording.LINE, text)
        );
    }

    /** A full page does not prove that there are no further rules. */
    private static String count(List<Rule> found) {
        return found.size() < MAX_OWNER_RULES
            ? String.valueOf(found.size())
            : AlertMessages.ALERT_RULES_AT_LEAST.text().formatted(found.size());
    }

    private static String describe(
        int number,
        Rule rule,
        List<AlertRecipients.Recipient> channels,
        AlertDeviceNames names
    ) {
        var state = rule.enabled()
            ? AlertMessages.ALERT_RULE_ENABLED
            : AlertMessages.ALERT_RULE_DISABLED;
        return AlertMessages.ALERT_RULE_ITEM.text().formatted(
            number,
            rule.name(),
            state.text(),
            AlertWording.scope(rule, names),
            AlertWording.condition(rule),
            AlertWording.delay(AlertWording.openingDelay(rule)),
            AlertWording.severity(rule.severity()),
            AlertWording.recipients(rule, channels)
        );
    }

    private static List<String> heading(UUID device, AlertDeviceNames names) {
        var text = new ArrayList<String>();
        if (device != null) {
            text.add(AlertMessages.RULE_REVIEW_DEVICE.text().formatted(names.name(device)));
        }
        return text;
    }

    private static UUID device(Map<String, Object> parameters) {
        Object device = parameters.get("deviceId");
        return device == null ? null : UUID.fromString(device.toString());
    }

    private static Instant instant(Object value) {
        return value == null ? null : Instant.parse(value.toString());
    }
}
