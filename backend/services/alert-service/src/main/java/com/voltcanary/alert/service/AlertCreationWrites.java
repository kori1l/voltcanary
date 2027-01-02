package com.voltcanary.alert.service;

import com.voltcanary.alert.deduplication.AlertDeduplicationService;
import com.voltcanary.alert.domain.Alert;
import com.voltcanary.alert.domain.AlertEventType;
import com.voltcanary.alert.domain.AlertRule;
import com.voltcanary.alert.domain.AnalyticsLevel;
import com.voltcanary.alert.domain.SuppressedEventType;
import com.voltcanary.alert.notification.port.AlertNotificationPort;
import com.voltcanary.alert.notification.port.AlertNotificationRequest;
import com.voltcanary.alert.repository.AlertRepository;
import com.voltcanary.common.events.alert.AlertRuleType;
import com.voltcanary.common.events.alert.AlertSeverity;
import com.voltcanary.common.events.alert.AlertStatus;
import com.voltcanary.common.events.alert.NotificationEventType;
import com.voltcanary.common.events.analytics.AnomalyDetectedEvent;
import com.voltcanary.common.events.analytics.RiskScoreChangedEvent;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class AlertCreationWrites {

    private static final String DEFAULT_TITLE = "Anomaly detected";
    /** Analytics can send other types too, so the text of the event is the key. */
    private static final Map<String, String> TITLES = Map.of(
        AlertRuleType.POWER_SPIKE.name(),
        "Power spike detected",
        AlertRuleType.CONSUMPTION_GROWTH.name(),
        "Consumption growth detected",
        AlertRuleType.LONG_CYCLE.name(),
        "Long cycle detected"
    );

    private final AlertRepository alertRepository;
    private final AlertDeduplicationService deduplicationService;
    private final AlertMaintenanceSuppressionService maintenanceSuppressionService;
    private final DeviceHistoryDeletion deletions;
    private final AlertNotificationPort alertNotificationPort;
    private final AlertEventWrites events;
    private final MeterRegistry meterRegistry;
    private final Clock clock;

    @Transactional
    public Alert handleAnomaly(AnomalyDetectedEvent event, UUID accountId) {
        if (!deletions.writable(event.deviceId())) {
            return null;
        }
        AlertSeverity severity = AnalyticsLevel.parse(
            event.severity(),
            AnalyticsLevel.MEDIUM
        ).alertSeverity();
        String type = valueOrDefault(event.type(), "ANOMALY");
        String deduplicationKey = deduplicationService.anomalyKey(event, severity, type);
        var existingBySourceEvent = deduplicationService.findBySourceEventId(event.eventId());
        if (existingBySourceEvent.isPresent()) {
            recordDeduplicationHit(existingBySourceEvent.get(), "source_event_id");
            return existingBySourceEvent.get();
        }
        if (
            maintenanceSuppressionService.suppressesEvent(
                event.deviceId(),
                event.eventId(),
                SuppressedEventType.ANOMALY_DETECTED,
                event.windowStart(),
                event.windowEnd(),
                event.detectedAt()
            )
        ) {
            return null;
        }
        var activeInWindow = deduplicationService.activeAnomaly(event, severity, deduplicationKey);
        if (activeInWindow.isPresent()) {
            recordDeduplicationHit(activeInWindow.get(), "active_window");
            return activeInWindow.get();
        }
        String createDeduplicationKey = deduplicationService
            .findByDeduplicationKey(deduplicationKey)
            .filter(existing -> existing.getStatus() == AlertStatus.RESOLVED)
            .map(existing -> deduplicationService.reopenedKey(deduplicationKey, event.eventId()))
            .orElse(deduplicationKey);
        return findOrCreateAlert(createDeduplicationKey, () ->
            open(
                anomalyAlert(event, accountId, severity, type, createDeduplicationKey),
                AlertEventType.ANOMALY_DETECTED,
                event
            )
        );
    }

    @Transactional
    public Alert handleRiskScoreChanged(RiskScoreChangedEvent event, UUID accountId) {
        if (!deletions.writable(event.deviceId())) {
            return null;
        }
        AlertSeverity severity = AnalyticsLevel.parse(
            event.riskLevel(),
            AnalyticsLevel.LOW
        ).alertSeverity();
        if (severity == AlertSeverity.INFO) {
            return null;
        }
        String type = "RISK_" + valueOrDefault(event.riskLevel(), "UNKNOWN");
        String deduplicationKey = deduplicationService.key(
            event.deviceId(),
            type,
            severity,
            event.changedAt()
        );
        var existingBySourceEvent = deduplicationService.findBySourceEventId(event.eventId());
        if (existingBySourceEvent.isPresent()) {
            recordDeduplicationHit(existingBySourceEvent.get(), "source_event_id");
            return existingBySourceEvent.get();
        }
        if (
            maintenanceSuppressionService.suppressesEvent(
                event.deviceId(),
                event.eventId(),
                SuppressedEventType.RISK_SCORE_CHANGED,
                event.windowStart(),
                event.windowEnd(),
                event.changedAt()
            )
        ) {
            return null;
        }
        var activeInWindow = deduplicationService.findActiveInWindow(
            event.deviceId(),
            type,
            severity,
            event.changedAt()
        );
        if (activeInWindow.isPresent()) {
            recordDeduplicationHit(activeInWindow.get(), "active_window");
            return activeInWindow.get();
        }
        String createDeduplicationKey = deduplicationService
            .findByDeduplicationKey(deduplicationKey)
            .filter(existing -> existing.getStatus() == AlertStatus.RESOLVED)
            .map(existing -> deduplicationService.reopenedKey(deduplicationKey, event.eventId()))
            .orElse(deduplicationKey);
        return findOrCreateAlert(createDeduplicationKey, () ->
            open(
                riskAlert(event, accountId, severity, type, createDeduplicationKey),
                AlertEventType.RISK_SCORE_CHANGED,
                event
            )
        );
    }

    Alert thresholdExceeded(AlertRule rule, Instant observedAt) {
        String key = rule.getId() + ":" + rule.getVersion() + ":" + observedAt;
        UUID source = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
        var type = rule.getRuleType().name();
        if (
            maintenanceSuppressionService.suppressesEvent(
                rule.getScopeId(),
                source,
                SuppressedEventType.THRESHOLD,
                observedAt,
                observedAt,
                observedAt
            )
        ) {
            return null;
        }
        var alert = new Alert();
        alert.setAccountId(rule.getAccountId());
        alert.setDeviceId(rule.getScopeId());
        alert.setSourceEventId(source);
        alert.setRuleId(rule.getId().toString());
        alert.setCalculationWindowStart(observedAt);
        alert.setCalculationWindowEnd(observedAt);
        alert.setDeduplicationKey(key);
        alert.setAlertType(type);
        alert.setTitle(rule.getName());
        alert.setDescription(
            rule.getDescription() == null ? rule.getName() : rule.getDescription()
        );
        alert.setSeverity(rule.getSeverity());
        alert.setCreatedAt(observedAt);
        return open(alert, AlertEventType.OPEN, Map.of("ruleVersion", rule.getVersion()));
    }

    private static Alert anomalyAlert(
        AnomalyDetectedEvent event,
        UUID accountId,
        AlertSeverity severity,
        String type,
        String deduplicationKey
    ) {
        var alert = new Alert();
        alert.setAccountId(accountId);
        alert.setDeviceId(event.deviceId());
        alert.setSourceEventId(event.eventId());
        alert.setAnomalyId(event.anomalyId());
        alert.setRuleId(event.ruleId());
        alert.setCalculationWindowStart(event.windowStart());
        alert.setCalculationWindowEnd(event.windowEnd());
        alert.setCalculationInputHash(event.inputHash());
        alert.setDeduplicationKey(deduplicationKey);
        alert.setAlertType(type);
        alert.setTitle(TITLES.getOrDefault(type, DEFAULT_TITLE));
        alert.setDescription(event.description());
        alert.setSeverity(severity);
        alert.setCreatedAt(event.detectedAt());
        return alert;
    }

    private static Alert riskAlert(
        RiskScoreChangedEvent event,
        UUID accountId,
        AlertSeverity severity,
        String type,
        String deduplicationKey
    ) {
        var alert = new Alert();
        alert.setAccountId(accountId);
        alert.setDeviceId(event.deviceId());
        alert.setSourceEventId(event.eventId());
        alert.setRiskScoreId(event.riskScoreId());
        alert.setCalculationWindowStart(event.windowStart());
        alert.setCalculationWindowEnd(event.windowEnd());
        alert.setCalculationInputHash(event.inputHash());
        alert.setDeduplicationKey(deduplicationKey);
        alert.setAlertType(type);
        alert.setTitle("Risk score changed to " + event.riskLevel());
        alert.setDescription(
            "Risk score is " + event.currentScore() + " (" + event.riskLevel() + ")."
        );
        alert.setSeverity(severity);
        alert.setCreatedAt(event.changedAt());
        return alert;
    }

    /** Stores a new alert, its first event and the request to notify. */
    private Alert open(Alert alert, AlertEventType eventType, Object payload) {
        alert.setId(UUID.randomUUID());
        alert.setStatus(AlertStatus.OPEN);
        if (alert.getCreatedAt() == null) {
            alert.setCreatedAt(clock.instant());
        }
        Alert saved = alertRepository.saveAndFlush(alert);
        UUID alertEventId = events.saveEvent(saved, eventType, null, null, payload);
        recordCreated(saved, eventType);
        alertNotificationPort.alertCreated(
            AlertNotificationRequest.fromAlert(
                saved,
                alertEventId,
                NotificationEventType.ALERT_CREATED,
                saved.getCreatedAt()
            )
        );
        return saved;
    }

    private Alert findOrCreateAlert(String deduplicationKey, AlertFactory factory) {
        return deduplicationService
            .findByDeduplicationKey(deduplicationKey)
            .orElseGet(factory::create);
    }

    private void recordCreated(Alert alert, AlertEventType eventType) {
        meterRegistry
            .counter(
                "alert.alerts.created",
                "alertType",
                safeTag(alert.getAlertType()),
                "severity",
                alert.getSeverity().name(),
                "eventType",
                eventType.name()
            )
            .increment();
        log.info(
            "alertCreated alertId={} deviceId={} sourceEventId={} alertType={} severity={} status={}",
            alert.getId(),
            alert.getDeviceId(),
            alert.getSourceEventId(),
            alert.getAlertType(),
            alert.getSeverity(),
            alert.getStatus()
        );
    }

    private void recordDeduplicationHit(Alert alert, String reason) {
        meterRegistry
            .counter(
                "alert.alerts.deduplicated",
                "reason",
                safeTag(reason),
                "alertType",
                safeTag(alert.getAlertType()),
                "severity",
                alert.getSeverity().name()
            )
            .increment();
        log.info(
            "alertDeduplicated alertId={} deviceId={} sourceEventId={} deduplicationKey={} reason={}",
            alert.getId(),
            alert.getDeviceId(),
            alert.getSourceEventId(),
            alert.getDeduplicationKey(),
            reason
        );
    }

    private String valueOrDefault(String value, String defaultValue) {
        return value == null || value.isBlank() ? defaultValue : value;
    }

    private String safeTag(String value) {
        return value == null || value.isBlank() ? "UNKNOWN" : value;
    }

    @FunctionalInterface
    private interface AlertFactory {
        Alert create();
    }
}
