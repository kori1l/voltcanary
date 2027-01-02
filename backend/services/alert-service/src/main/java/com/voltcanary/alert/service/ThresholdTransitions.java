package com.voltcanary.alert.service;

import com.voltcanary.alert.domain.AlertEventType;
import com.voltcanary.alert.notification.port.AlertNotificationPort;
import com.voltcanary.alert.notification.port.AlertNotificationRequest;
import com.voltcanary.alert.repository.AlertRepository;
import com.voltcanary.alert.repository.AlertRuleRepository;
import com.voltcanary.alert.repository.ThresholdObservationRepository;
import com.voltcanary.alert.repository.ThresholdObservationRepository.Cursor;
import com.voltcanary.common.events.alert.AlertRuleScopeType;
import com.voltcanary.common.events.alert.AlertStatus;
import com.voltcanary.common.events.alert.NotificationEventType;
import com.voltcanary.common.events.analytics.ThresholdWindowEvent;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ThresholdTransitions {

    private final AlertRuleRepository rules;
    private final AlertRuleDefinition definition;
    private final ThresholdObservationRepository observations;
    private final DeviceHistoryDeletion deletions;
    private final AlertCreationWrites creation;
    private final AlertRepository alerts;
    private final AlertEventWrites events;
    private final AlertNotificationPort notifications;

    @Transactional
    public void apply(ThresholdWindowEvent window, UUID account) {
        if (account == null || !deletions.writable(window.deviceId())) {
            return;
        }
        var rule = rules.lockOwned(window.ruleId(), account).orElse(null);
        if (
            rule == null ||
            !rule.isEnabled() ||
            rule.getVersion() != window.ruleVersion() ||
            rule.getScopeType() != AlertRuleScopeType.DEVICE ||
            !window.deviceId().equals(rule.getScopeId()) ||
            !Boolean.TRUE.equals(
                definition.readConfig(rule.getConfigJson()).get(ThresholdWindowEvent.AUTO_RECOVERY)
            )
        ) {
            return;
        }
        Cursor previous = observations.read(rule.getId());
        Cursor cursor =
            previous == null || previous.version() != rule.getVersion()
                ? new Cursor(rule.getVersion(), rule.getUpdatedAt(), null)
                : previous;
        for (var observation : window.observations()) {
            var at = observation.at().truncatedTo(ChronoUnit.MICROS);
            if (!at.isAfter(cursor.at())) {
                continue;
            }
            UUID active = cursor.active();
            if (observation.exceeded() && active == null) {
                var opened = creation.thresholdExceeded(rule, at);
                if (opened != null) {
                    active = opened.getId();
                }
            } else if (!observation.exceeded() && active != null) {
                recover(active, account, window, at);
                active = null;
            }
            cursor = new Cursor(rule.getVersion(), at, active);
        }
        if (!cursor.equals(previous) && cursor.at().isAfter(rule.getUpdatedAt())) {
            observations.save(rule.getId(), cursor);
        }
    }

    private void recover(UUID id, UUID account, ThresholdWindowEvent window, Instant at) {
        var alert = alerts.lockById(id).orElseThrow();
        if (alert.getStatus() == AlertStatus.RESOLVED) {
            return;
        }
        if (
            !account.equals(alert.getAccountId()) ||
            !window.deviceId().equals(alert.getDeviceId()) ||
            !window.ruleId().toString().equals(alert.getRuleId())
        ) {
            throw new IllegalStateException();
        }
        alert.setStatus(AlertStatus.RESOLVED);
        alert.setResolvedAt(at);
        var type = NotificationEventType.ALERT_RECOVERED;
        var event = events.saveEvent(
            alert,
            AlertEventType.ALERT_RECOVERED,
            null,
            null,
            window.eventId()
        );
        notifications.alertRecovered(AlertNotificationRequest.fromAlert(alert, event, type, at));
    }
}
