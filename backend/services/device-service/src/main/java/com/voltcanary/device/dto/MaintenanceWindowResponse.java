package com.voltcanary.device.dto;

import com.voltcanary.common.events.device.MaintenanceStatus;
import java.time.Instant;
import java.util.UUID;

public record MaintenanceWindowResponse(
    UUID id,
    UUID accountId,
    UUID deviceId,
    UUID operationId,
    String title,
    String description,
    Instant startAt,
    Instant endAt,
    MaintenanceStatus status,
    boolean suppressAlerts,
    boolean excludeFromAnalytics,
    boolean excludeFromMl,
    Instant cancelledAt,
    String cancellationReason,
    UUID createdBy,
    UUID updatedBy,
    Instant createdAt,
    Instant updatedAt,
    long version
) {}
