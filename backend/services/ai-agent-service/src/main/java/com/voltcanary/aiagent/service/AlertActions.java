package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.i18n.AlertMessages;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.port.AlertReads;
import com.voltcanary.aiagent.port.AlertReads.Alert;
import com.voltcanary.common.events.alert.AlertStatus;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/** Confirmed changes of alerts and rules. Each one reports the state that its owner holds afterwards. */
@RequiredArgsConstructor
public final class AlertActions {

    static final String EXPECTED_VERSION = "expectedVersion";
    static final String REASON = "reason";
    private static final String ALERT_ROUTE = "/alerts?alertId=";

    private final RestClient client;
    private final AlertReads alerts;

    Map<String, Object> acknowledge(AgentAction action, String authorization) {
        var alert = act(action, "ack", Map.of(), authorization);
        return switch (alert.status()) {
            case ACKNOWLEDGED -> result(
                alert,
                AlertMessages.ALERT_ACKNOWLEDGED_RESULT.text().formatted(
                    alert.title(),
                    AlertWording.time(alert.acknowledgedAt())
                )
            );
            case RESOLVED -> result(alert, alreadyClosed(alert));
            case OPEN -> throw unchanged();
        };
    }

    Map<String, Object> resolve(AgentAction action, String authorization) {
        Object reason = action.parameters().get(REASON);
        var body = reason == null ? Map.<String, Object>of() : Map.of(REASON, reason);
        var alert = act(action, "resolve", body, authorization);
        if (alert.status() != AlertStatus.RESOLVED) {
            throw unchanged();
        }
        return result(
            alert,
            alert.resolvedBy() == null
                ? alreadyClosed(alert)
                : AlertMessages.ALERT_RESOLVED_RESULT.text().formatted(
                      alert.title(),
                      AlertWording.time(alert.resolvedAt())
                  )
        );
    }

    /** The owner keeps the first acknowledgement and the first closing, so a repeat is harmless. */
    private Alert act(
        AgentAction action,
        String operation,
        Map<String, Object> body,
        String authorization
    ) {
        UUID id = UUID.fromString(String.valueOf(action.parameters().get(AlertChoices.ALERT_ID)));
        client
            .post()
            .uri("/alerts/{alertId}/{operation}", id, operation)
            .header("Authorization", authorization)
            .body(body)
            .retrieve()
            .toBodilessEntity();
        return alerts.alert(id, authorization);
    }

    private static String alreadyClosed(Alert alert) {
        return AlertMessages.ALERT_CLOSED_BEFORE_ACTION.text().formatted(
            alert.title(),
            AlertWording.time(alert.resolvedAt())
        );
    }

    private static IllegalStateException unchanged() {
        return new IllegalStateException("The alert owner did not change the alert");
    }

    private static Map<String, Object> result(Alert alert, String summary) {
        return Map.of(
            AlertChoices.ALERT_ID,
            alert.id(),
            "alert",
            alert,
            "summary",
            summary,
            "route",
            ALERT_ROUTE + alert.id()
        );
    }

    /** Sends only the reviewed changes together with the version that they were reviewed against. */
    Map<String, Object> updateRule(AgentAction action, String authorization) {
        UUID id = UUID.fromString(String.valueOf(action.parameters().get(AlertChoices.RULE_ID)));
        var changes = new LinkedHashMap<>(action.parameters());
        changes.remove(AlertChoices.RULE_ID);
        try {
            client
                .put()
                .uri("/alert-rules/{ruleId}", id)
                .header("Authorization", authorization)
                .body(changes)
                .retrieve()
                .toBodilessEntity();
        } catch (HttpClientErrorException.Conflict conflict) {
            // A lost response leaves the next version behind. Its values tell it from a foreign edit.
            changes.remove(EXPECTED_VERSION);
            if (!holds(stored(id, authorization), changes)) {
                throw conflict;
            }
        }
        var rule = stored(id, authorization);
        return Map.of(
            AlertChoices.RULE_ID,
            id,
            "rule",
            rule,
            "summary",
            AlertMessages.RULE_CHANGED_RESULT.text().formatted(rule.get("name"))
        );
    }

    /** The write may already have happened, so an unreadable rule is an unknown outcome. */
    @SuppressWarnings("unchecked")
    private Map<String, Object> stored(UUID id, String authorization) {
        try {
            Map<String, Object> rule = client
                .get()
                .uri("/alert-rules/{ruleId}", id)
                .header("Authorization", authorization)
                .retrieve()
                .body(Map.class);
            if (rule != null && id.toString().equals(rule.get("id"))) {
                return rule;
            }
        } catch (RestClientResponseException unreadable) {
            throw new IllegalStateException("The changed alert rule is unreadable", unreadable);
        }
        throw new IllegalStateException("The changed alert rule could not be read back");
    }

    private static boolean holds(Object stored, Object requested) {
        if (requested instanceof Map<?, ?> fields) {
            return (
                stored instanceof Map<?, ?> values &&
                fields
                    .entrySet()
                    .stream()
                    .allMatch(field -> holds(values.get(field.getKey()), field.getValue()))
            );
        }
        if (requested instanceof List<?> items) {
            return stored instanceof List<?> values && values.equals(items);
        }
        if (requested instanceof Number number && stored instanceof Number value) {
            return (
                new BigDecimal(number.toString()).compareTo(new BigDecimal(value.toString())) == 0
            );
        }
        return requested.equals(stored);
    }
}
