package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.i18n.AlertMessages;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.port.AlertDestinationReads;
import com.voltcanary.aiagent.port.AlertReads;
import com.voltcanary.aiagent.port.AlertReads.Alert;
import com.voltcanary.aiagent.port.AlertReads.Delivery;
import com.voltcanary.aiagent.port.AlertReads.Rule;
import com.voltcanary.aiagent.port.PrimaryDeviceReads;
import com.voltcanary.aiagent.port.TelemetryEvidenceReads;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.events.alert.AlertRuleConditionType;
import com.voltcanary.common.events.alert.AlertStatus;
import com.voltcanary.common.events.alert.NotificationEventType;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;

/** Recorded facts about one alert. What caused it stays open, and a missing fact is named as missing. */
@RequiredArgsConstructor
public final class AlertExplanation {

    /** The evidence interval excludes its end, and the last reading belongs to the opening. */
    private static final Duration INCLUDE_LAST_READING = Duration.ofMillis(1);
    /** A single reading needs its surroundings to be visible on the chart. */
    private static final Duration CHART_MARGIN = Duration.ofMinutes(30);

    private final AlertReads alerts;
    private final AlertDestinationReads destinations;
    private final PrimaryDeviceReads devices;
    private final TelemetryEvidenceReads telemetry;

    Map<String, Object> read(Map<String, Object> parameters, String authorization) {
        UUID id = UUID.fromString(String.valueOf(parameters.get(AlertChoices.ALERT_ID)));
        var alert = alerts.alert(id, authorization);
        var ruleId = userRule(alert);
        var rule = ruleId.flatMap(value -> optional(() -> alerts.rule(value, authorization)));
        var names = new AlertDeviceNames(devices, authorization);
        var text = new ArrayList<String>();
        text.add(
            AlertMessages.ALERT_EXPLAIN_TITLE.text().formatted(
                alert.title(),
                names.name(alert.deviceId()),
                AlertWording.severity(alert.severity())
            )
        );
        text.add(AlertMessages.ALERT_EXPLAIN_STATE.text().formatted(lifecycle(alert)));
        text.add(source(alert, ruleId.isPresent(), rule.orElse(null)));
        rule.filter(known -> known.updatedAt() != null)
            .filter(known -> known.updatedAt().isAfter(alert.createdAt()))
            .ifPresent(known ->
                text.add(
                    AlertMessages.ALERT_RULE_EDITED_LATER.text().formatted(
                        AlertWording.time(known.updatedAt())
                    )
                )
            );
        rule.ifPresent(known -> text.addAll(readings(alert, known, authorization)));
        var deliveries = optional(() -> alerts.deliveries(id, authorization));
        text.addAll(describe(deliveries.orElse(null), authorization));
        text.add(AssistantMessages.INTERVAL_CAUSE_UNKNOWN.text());
        var result = new LinkedHashMap<String, Object>();
        result.put("summary", String.join(AlertWording.LINE, text));
        result.put("alert", alert);
        rule.ifPresent(known -> result.put("rule", known));
        deliveries.ifPresent(known -> result.put("deliveries", known));
        result.put("route", route(alert, rule.orElse(null)));
        return result;
    }

    /** Built-in checks use a name instead of the ID of a rule that the company owns. */
    static Optional<UUID> userRule(Alert alert) {
        try {
            return Optional.ofNullable(alert.ruleId()).map(UUID::fromString);
        } catch (IllegalArgumentException builtIn) {
            return Optional.empty();
        }
    }

    private static String lifecycle(Alert alert) {
        String state = AlertWording.lifecycle(alert);
        if (alert.status() != AlertStatus.RESOLVED) {
            return state;
        }
        if (alert.resolvedBy() == null) {
            return state + " " + AlertMessages.ALERT_CLOSED_BY_RECOVERY.text();
        }
        return (
            state +
            " " +
            AlertMessages.ALERT_CLOSED_BY_PERSON.text().formatted(
                Objects.requireNonNullElse(alert.resolutionReason(), "")
            )
        );
    }

    private static String source(Alert alert, boolean ownRule, Rule rule) {
        if (rule != null) {
            return AlertMessages.ALERT_EXPLAIN_RULE.text().formatted(
                rule.name(),
                AlertWording.condition(rule),
                AlertWording.delay(AlertWording.openingDelay(rule))
            );
        }
        return (
            ownRule ? AlertMessages.ALERT_RULE_UNAVAILABLE : AlertMessages.ALERT_BUILT_IN_CHECK
        ).text();
    }

    private List<String> readings(Alert alert, Rule rule, String authorization) {
        Instant from = Objects.requireNonNullElse(
            alert.calculationWindowStart(),
            alert.createdAt()
        );
        Instant to = Objects.requireNonNullElse(alert.calculationWindowEnd(), alert.createdAt());
        var evidence = optional(() ->
            telemetry.interval(
                alert.deviceId(),
                rule.metric(),
                from,
                (to.isBefore(from) ? from : to).plus(INCLUDE_LAST_READING),
                null,
                authorization
            )
        );
        var text = new ArrayList<String>();
        evidence.ifPresent(facts -> {
            for (var series : facts.path("series")) {
                if (series.path("count").asLong() > 0) {
                    text.add(
                        AlertMessages.ALERT_READING.text().formatted(
                            series.path("sourceId").asText(),
                            point(decisive(rule, series), series.path("unit").asText())
                        )
                    );
                }
            }
        });
        return text.isEmpty() ? List.of(AlertMessages.ALERT_READING_MISSING.text()) : text;
    }

    /** The reading furthest beyond the limit; for other conditions the last one before the opening. */
    private static JsonNode decisive(Rule rule, JsonNode series) {
        if (rule.conditionType() == AlertRuleConditionType.ABOVE_THRESHOLD) {
            return series.path("maximum");
        }
        return rule.conditionType() == AlertRuleConditionType.BELOW_THRESHOLD
            ? series.path("minimum")
            : series.path("last");
    }

    private static String point(JsonNode point, String unit) {
        return AssistantMessages.INTERVAL_POINT.text().formatted(
            Double.toString(point.path("value").doubleValue()),
            unit,
            point.path("recordedAt").asText()
        );
    }

    private List<String> describe(List<Delivery> deliveries, String authorization) {
        if (deliveries == null) {
            return List.of(AlertMessages.ALERT_DELIVERIES_UNAVAILABLE.text());
        }
        if (deliveries.isEmpty()) {
            return List.of(AlertMessages.ALERT_DELIVERIES_NONE.text());
        }
        var names = new HashMap<UUID, String>();
        optional(() -> AlertRecipients.read(destinations.channels(authorization))).ifPresent(
            channels -> channels.forEach(channel -> names.put(channel.id(), channel.name()))
        );
        var text = new ArrayList<String>();
        text.add(AlertMessages.ALERT_DELIVERIES.text());
        for (var delivery : deliveries) {
            text.add(
                AlertMessages.ALERT_DELIVERY.text().formatted(
                    names.getOrDefault(delivery.channelId(), delivery.channelType().name()),
                    event(delivery.deliveryEventType()),
                    outcome(delivery)
                )
            );
        }
        return text;
    }

    private static String event(NotificationEventType event) {
        return switch (event) {
            case ALERT_CREATED -> AlertMessages.ALERT_EVENT_OPENED.text();
            case ALERT_RECOVERED -> AlertMessages.ALERT_EVENT_RECOVERED.text();
            case ALERT_ESCALATED -> AlertMessages.ALERT_EVENT_ESCALATED.text();
            case
                NOTIFICATION_TEST,
                CONFIGURABLE_RULE_MATCHED,
                MANUAL -> AlertMessages.ALERT_EVENT_OTHER.text();
        };
    }

    private static String outcome(Delivery delivery) {
        return switch (delivery.status()) {
            case PENDING, PROCESSING -> AlertMessages.ALERT_DELIVERY_PENDING.text();
            case SENT -> AlertMessages.ALERT_DELIVERY_SENT.text().formatted(
                AlertWording.time(delivery.sentAt())
            );
            case RETRYING -> AlertMessages.ALERT_DELIVERY_RETRYING.text().formatted(
                AlertWording.time(delivery.nextAttemptAt())
            );
            case FAILED -> AlertMessages.ALERT_DELIVERY_FAILED.text();
            case DISABLED -> AlertMessages.ALERT_DELIVERY_DISABLED.text();
        };
    }

    private static String route(Alert alert, Rule rule) {
        var parameters = new HashMap<String, Object>();
        parameters.put("metric", rule == null ? null : rule.metric());
        Instant start = Objects.requireNonNullElse(
            alert.calculationWindowStart(),
            alert.createdAt()
        );
        Instant end = Objects.requireNonNullElse(alert.calculationWindowEnd(), alert.createdAt());
        parameters.put("from", start.minus(CHART_MARGIN));
        parameters.put("to", end.plus(CHART_MARGIN));
        parameters.put("alertId", alert.id());
        return TelemetryRoute.of(alert.deviceId(), parameters);
    }

    /** The alert was read, so one unavailable detail does not withhold the rest. */
    static <T> Optional<T> optional(Supplier<T> read) {
        try {
            return Optional.ofNullable(read.get());
        } catch (ApplicationFailure unavailable) {
            return Optional.empty();
        }
    }
}
