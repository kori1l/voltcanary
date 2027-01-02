package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.model.AgentAction;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/** Creates a reviewed rule and tests a rule against stored readings. */
public final class LegacyAlertOperations {

    private final RestClient alertClient;

    public LegacyAlertOperations(RestClient alertClient) {
        this.alertClient = alertClient;
    }

    /** The result is what the owner stored under this key, not what was sent. */
    @SuppressWarnings("unchecked")
    Map<String, Object> createAlertRule(
        AgentAction action,
        String authorization,
        String idempotencyKey
    ) {
        Map<String, Object> created = alertClient
            .post()
            .uri("/alert-rules")
            .header("Authorization", authorization)
            .header("Idempotency-Key", idempotencyKey)
            .body(alertRuleBody(action.parameters()))
            .retrieve()
            .body(Map.class);
        if (created == null || created.get("id") == null) {
            throw new IllegalStateException("The alert owner returned no rule id");
        }
        Object id = created.get("id");
        return resultWith("ruleId", id, "rule", readBack(id, authorization));
    }

    /** The write already happened, so an unreadable rule is an unknown outcome, not a rejection. */
    @SuppressWarnings("unchecked")
    private Map<String, Object> readBack(Object id, String authorization) {
        try {
            Map<String, Object> stored = alertClient
                .get()
                .uri("/alert-rules/{ruleId}", id)
                .header("Authorization", authorization)
                .retrieve()
                .body(Map.class);
            if (stored != null && id.equals(stored.get("id"))) {
                return stored;
            }
        } catch (RestClientResponseException unreadable) {
            throw new IllegalStateException("The saved alert rule is unreadable", unreadable);
        }
        throw new IllegalStateException("The saved alert rule could not be read back");
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> testAlertRule(AgentAction action, String authorization) {
        Map<String, Object> body = new LinkedHashMap<>();
        putIfPresent(body, "deviceId", action.parameters().get("deviceId"));
        putIfPresent(body, "from", action.parameters().get("from"));
        putIfPresent(body, "to", action.parameters().get("to"));
        body.put("rule", alertRuleBody(action.parameters()));
        Map<String, Object> response = alertClient
            .post()
            .uri("/alert-rules/test")
            .header("Authorization", authorization)
            .body(body)
            .retrieve()
            .body(Map.class);
        return Map.of("ruleTest", response);
    }

    private Map<String, Object> alertRuleBody(Map<String, Object> parameters) {
        Map<String, Object> body = new LinkedHashMap<>();
        for (String key : new String[] {
            "name",
            "description",
            "ruleType",
            "enabled",
            "scopeType",
            "scopeId",
            "deviceType",
            "metric",
            "conditionType",
            "threshold",
            "thresholdUnit",
            "baselineMultiplier",
            "minPoints",
            "severity",
            "cooldownSeconds",
            "deduplicationWindowSeconds",
            "notificationChannelIds",
            "config",
        }) {
            putIfPresent(body, key, parameters.get(key));
        }
        return body;
    }

    private Map<String, Object> resultWith(
        String idKey,
        Object idValue,
        String objectKey,
        Object objectValue
    ) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put(idKey, idValue);
        result.put(objectKey, objectValue);
        return result;
    }

    private void putIfPresent(Map<String, Object> body, String key, Object value) {
        if (value != null && !value.toString().isBlank()) {
            body.put(key, value);
        }
    }
}
