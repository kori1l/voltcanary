package com.voltcanary.alert.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.alert.domain.Alert;
import com.voltcanary.alert.domain.AlertEvent;
import com.voltcanary.alert.domain.AlertEventType;
import com.voltcanary.alert.domain.AlertSuppression;
import com.voltcanary.alert.domain.MaintenanceWindowReadModel;
import com.voltcanary.alert.domain.SuppressedEventType;
import com.voltcanary.alert.domain.SuppressionReason;
import com.voltcanary.alert.repository.AlertEventRepository;
import com.voltcanary.alert.repository.AlertRepository;
import com.voltcanary.alert.repository.AlertSuppressionRepository;
import com.voltcanary.alert.repository.MaintenanceWindowReadModelRepository;
import com.voltcanary.common.events.alert.AlertStatus;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class AlertMaintenanceSuppressionService {

    private final MaintenanceWindowReadModelRepository maintenanceRepository;
    private final AlertSuppressionRepository suppressionRepository;
    private final AlertRepository alertRepository;
    private final AlertEventRepository alertEventRepository;
    private final MeterRegistry meterRegistry;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Transactional
    public boolean suppressesEvent(
        UUID deviceId,
        UUID sourceEventId,
        SuppressedEventType sourceEventType,
        Instant from,
        Instant to,
        Instant eventTime
    ) {
        Instant normalizedFrom = from == null ? eventTime : from;
        Instant normalizedTo = normalizeTo(to, normalizedFrom);
        return maintenanceRepository
            .findActiveOverlapping(deviceId, normalizedFrom, normalizedTo)
            .stream()
            .filter(MaintenanceWindowReadModel::isSuppressAlerts)
            .findFirst()
            .map(window -> {
                if (
                    sourceEventId == null ||
                    !suppressionRepository.existsBySourceEventId(sourceEventId)
                ) {
                    suppressionRepository.saveAndFlush(
                        suppression(
                            deviceId,
                            null,
                            sourceEventId,
                            sourceEventType,
                            window,
                            SuppressionReason.EVENT_SUPPRESSED_BY_MAINTENANCE,
                            eventTime
                        )
                    );
                }
                meterRegistry
                    .counter("alert.maintenance.suppressions", "outcome", "event_suppressed")
                    .increment();
                log.info(
                    "alertSuppressedByMaintenance deviceId={} sourceEventId={} sourceEventType={} maintenanceWindowId={}",
                    deviceId,
                    sourceEventId,
                    sourceEventType,
                    window.getMaintenanceWindowId()
                );
                return true;
            })
            .orElse(false);
    }

    @Transactional
    public int autoResolveOverlappingAlerts(MaintenanceWindowReadModel window) {
        if (window.getCancelledAt() != null || !window.isSuppressAlerts()) {
            return 0;
        }
        List<Alert> alerts = alertRepository.findSuppressibleOverlapping(
            window.getDeviceId(),
            window.getMaintenanceWindowId(),
            window.getStartAt(),
            window.getEndAt(),
            AlertStatus.RESOLVED
        );
        Set<UUID> recordedSourceEvents = recordedSourceEvents(alerts);
        for (Alert alert : alerts) {
            alert.setStatus(AlertStatus.RESOLVED);
            alert.setResolvedAt(clock.instant());
            alert.setResolvedBy(null);
            alert.setResolutionReason(
                "Auto-resolved because the device is in a maintenance window."
            );
            alertRepository.save(alert);
            saveAlertEvent(alert, window);
            if (
                alert.getSourceEventId() == null ||
                !recordedSourceEvents.contains(alert.getSourceEventId())
            ) {
                suppressionRepository.save(
                    suppression(
                        alert.getDeviceId(),
                        alert.getId(),
                        alert.getSourceEventId(),
                        SuppressedEventType.EXISTING_ALERT,
                        window,
                        SuppressionReason.AUTO_RESOLVED_BY_MAINTENANCE,
                        alert.getCreatedAt()
                    )
                );
            }
        }
        int resolved = alerts.size();
        if (resolved > 0) {
            meterRegistry
                .counter("alert.maintenance.suppressions", "outcome", "alerts_auto_resolved")
                .increment(resolved);
            log.info(
                "alertsAutoResolvedByMaintenance maintenanceWindowId={} deviceId={} resolved={}",
                window.getMaintenanceWindowId(),
                window.getDeviceId(),
                resolved
            );
        }
        return resolved;
    }

    private Set<UUID> recordedSourceEvents(List<Alert> alerts) {
        List<UUID> sourceEvents = alerts
            .stream()
            .map(Alert::getSourceEventId)
            .filter(Objects::nonNull)
            .toList();
        return sourceEvents.isEmpty()
            ? Set.of()
            : suppressionRepository.findRecordedSourceEvents(sourceEvents);
    }

    private AlertSuppression suppression(
        UUID deviceId,
        UUID alertId,
        UUID sourceEventId,
        SuppressedEventType sourceEventType,
        MaintenanceWindowReadModel window,
        SuppressionReason reason,
        Instant eventTime
    ) {
        Instant now = clock.instant();
        AlertSuppression suppression = new AlertSuppression();
        suppression.setId(UUID.randomUUID());
        suppression.setDeviceId(deviceId);
        suppression.setAlertId(alertId);
        suppression.setSourceEventId(sourceEventId);
        suppression.setSourceEventType(sourceEventType);
        suppression.setMaintenanceWindowId(window.getMaintenanceWindowId());
        suppression.setMaintenanceWindowVersion(window.getVersion());
        suppression.setSuppressionReason(reason);
        suppression.setEventTime(eventTime == null ? now : eventTime);
        suppression.setCreatedAt(now);
        return suppression;
    }

    private void saveAlertEvent(Alert alert, MaintenanceWindowReadModel window) {
        UUID eventId = UUID.randomUUID();
        Instant createdAt = clock.instant();
        AlertEvent event = new AlertEvent();
        event.setId(eventId);
        event.setAlertId(alert.getId());
        event.setEventType(AlertEventType.AUTO_RESOLVED_BY_MAINTENANCE);
        event.setPayloadJson(
            writeJson(
                new AlertEventPayload(
                    eventId,
                    alert.getId(),
                    AlertEventType.AUTO_RESOLVED_BY_MAINTENANCE,
                    createdAt,
                    alert.getStatus(),
                    alert.getResolutionReason(),
                    Map.of(
                        "deviceId",
                        alert.getDeviceId(),
                        "maintenanceWindowId",
                        window.getMaintenanceWindowId(),
                        "maintenanceWindowVersion",
                        window.getVersion()
                    )
                )
            )
        );
        event.setCreatedAt(createdAt);
        alertEventRepository.save(event);
    }

    private Instant normalizeTo(Instant to, Instant from) {
        if (to != null && from != null && to.isAfter(from)) {
            return to;
        }
        Instant base = from == null ? clock.instant() : from;
        return base.plusMillis(1);
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(
                "Failed to write alert maintenance event JSON",
                exception
            );
        }
    }

    private record AlertEventPayload(
        UUID eventId,
        UUID alertId,
        AlertEventType action,
        Instant timestamp,
        AlertStatus status,
        String reason,
        Map<String, Object> context
    ) {}
}
