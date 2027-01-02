package com.voltcanary.alert.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.alert.domain.Alert;
import com.voltcanary.alert.domain.AlertEvent;
import com.voltcanary.alert.domain.AlertEventType;
import com.voltcanary.alert.notification.port.AlertNotificationPort;
import com.voltcanary.alert.notification.port.AlertNotificationRequest;
import com.voltcanary.alert.repository.AlertEventRepository;
import com.voltcanary.alert.repository.AlertRepository;
import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.events.alert.AlertStatus;
import com.voltcanary.common.events.alert.NotificationEventType;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records the escalation of one page of alerts together with its delivery attempts. Called through
 * a Spring proxy, so every page is a transaction of its own.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AlertEscalationWrites {

    static final int PAGE_SIZE = 100;

    private final AlertRepository alertRepository;
    private final AlertEventRepository alertEventRepository;
    private final AlertNotificationPort alertNotificationPort;
    private final MeterRegistry meterRegistry;
    private final ObjectMapper objectMapper;

    /** @param more true when the page was full, so newer alerts can still wait for the next page */
    public record Page(int escalated, boolean more) {}

    @Transactional
    public Page escalatePage(AlertSeverity severity, Duration threshold, Instant now) {
        List<Alert> candidates = alertRepository.lockOldestWithoutEvent(
            AlertStatus.OPEN,
            severity,
            now.minus(threshold),
            AlertEventType.ESCALATED,
            Limit.of(PAGE_SIZE)
        );
        if (candidates.isEmpty()) {
            return new Page(0, false);
        }
        // Another scan can have escalated an alert while this one waited for the lock.
        Set<UUID> alreadyEscalated = alertEventRepository.findAlertIdsWithEvent(
            candidates.stream().map(Alert::getId).toList(),
            AlertEventType.ESCALATED
        );
        int escalated = 0;
        for (Alert alert : candidates) {
            if (alert.getStatus() != AlertStatus.OPEN || alreadyEscalated.contains(alert.getId())) {
                continue;
            }
            UUID alertEventId = saveEscalationEvent(alert, threshold, now);
            alertNotificationPort.alertEscalated(
                AlertNotificationRequest.fromAlert(
                    alert,
                    alertEventId,
                    NotificationEventType.ALERT_ESCALATED,
                    now
                )
            );
            meterRegistry
                .counter(
                    "alert.escalations",
                    "severity",
                    severity.name(),
                    "alertType",
                    safeTag(alert.getAlertType())
                )
                .increment();
            log.info(
                "alertEscalated alertId={} deviceId={} severity={} ageSeconds={}",
                alert.getId(),
                alert.getDeviceId(),
                severity,
                Duration.between(alert.getCreatedAt(), now).toSeconds()
            );
            escalated++;
        }
        return new Page(escalated, candidates.size() == PAGE_SIZE);
    }

    private UUID saveEscalationEvent(Alert alert, Duration threshold, Instant now) {
        UUID eventId = UUID.randomUUID();
        AlertEvent event = new AlertEvent();
        event.setId(eventId);
        event.setAlertId(alert.getId());
        event.setEventType(AlertEventType.ESCALATED);
        event.setActorId(null);
        event.setCreatedAt(now);
        event.setDeduplicationKey(alert.getId() + ":" + AlertEventType.ESCALATED);
        event.setPayloadJson(writeJson(escalationPayload(eventId, alert, threshold, now)));
        alertEventRepository.saveAndFlush(event);
        return eventId;
    }

    private Map<String, Object> escalationPayload(
        UUID eventId,
        Alert alert,
        Duration threshold,
        Instant now
    ) {
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("deviceId", alert.getDeviceId());
        context.put("sourceEventId", alert.getSourceEventId());
        context.put("anomalyId", alert.getAnomalyId());
        context.put("riskScoreId", alert.getRiskScoreId());
        context.put("ruleId", alert.getRuleId());
        context.put("calculationWindowStart", alert.getCalculationWindowStart());
        context.put("calculationWindowEnd", alert.getCalculationWindowEnd());
        context.put("calculationInputHash", alert.getCalculationInputHash());
        context.put("thresholdSeconds", threshold.toSeconds());
        context.put("ageSeconds", Duration.between(alert.getCreatedAt(), now).toSeconds());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", eventId);
        payload.put("alertId", alert.getId());
        payload.put("actorId", null);
        payload.put("action", AlertEventType.ESCALATED);
        payload.put("timestamp", now);
        payload.put("status", alert.getStatus().name());
        payload.put("reason", "Alert was not acknowledged before escalation threshold.");
        payload.put("context", context);
        return payload;
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Failed to write escalation event JSON", exception);
        }
    }

    private String safeTag(String value) {
        return value == null || value.isBlank() ? "UNKNOWN" : value;
    }
}
