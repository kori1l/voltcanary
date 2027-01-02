package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.port.AlertReads.Alert;
import com.voltcanary.aiagent.port.AlertReads.Rule;
import com.voltcanary.common.events.alert.AlertRuleConditionType;
import com.voltcanary.common.events.alert.AlertRuleScopeType;
import com.voltcanary.common.events.alert.AlertRuleType;
import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.events.alert.AlertStatus;
import com.voltcanary.common.events.analytics.ThresholdWindowEvent;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** One fridge with one rule and alerts in each state. */
final class AlertFixture {

    static final String AUTH = "Bearer fixture";
    static final UUID FRIDGE = UUID.fromString("00000000-0000-0000-0000-00000000000f");
    static final UUID DAY = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    static final UUID NIGHT = UUID.fromString("00000000-0000-0000-0000-0000000000d2");
    static final Instant OPENED = Instant.parse("2027-01-01T10:00:00Z");
    static final Instant LATER = Instant.parse("2027-01-01T10:30:00Z");
    static final int VERSION = 3;
    static final int DELAY = 300;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private AlertFixture() {}

    static Alert alert(UUID id, UUID rule, AlertStatus status) {
        boolean closed = status == AlertStatus.RESOLVED;
        return new Alert(
            id,
            FRIDGE,
            rule == null ? "builtin" : rule.toString(),
            "Fridge is warm",
            AlertSeverity.HIGH,
            status,
            OPENED,
            OPENED,
            OPENED,
            status == AlertStatus.OPEN ? null : LATER,
            closed ? LATER : null,
            null,
            null
        );
    }

    static Rule rule(UUID id) {
        return rule(
            id,
            Map.of(
                ThresholdWindowEvent.AUTO_RECOVERY,
                true,
                ThresholdWindowEvent.OPENING_DELAY_SECONDS,
                DELAY,
                "keptSetting",
                "kept"
            ),
            AlertRuleScopeType.DEVICE
        );
    }

    static Rule rule(UUID id, Map<String, Object> config, AlertRuleScopeType scope) {
        return new Rule(
            id,
            "Warm fridge",
            AlertRuleType.THRESHOLD,
            true,
            scope,
            scope == AlertRuleScopeType.DEVICE ? FRIDGE : null,
            "temperatureC",
            AlertRuleConditionType.ABOVE_THRESHOLD,
            new BigDecimal("8.0"),
            "C",
            AlertSeverity.HIGH,
            List.of(DAY),
            config,
            VERSION,
            OPENED.minusSeconds(DELAY)
        );
    }

    static JsonNode json(String text) {
        try {
            return MAPPER.readTree(text);
        } catch (JsonProcessingException invalid) {
            throw new IllegalArgumentException(invalid);
        }
    }

    static JsonNode channels() {
        return json(
            """
            [{"id":"%s","name":"Day shift","enabled":true},{"id":"%s","name":"Night shift","enabled":true}]
            """.formatted(DAY, NIGHT)
        );
    }
}
