package com.voltcanary.analytics.dto;

import com.voltcanary.common.events.device.MaintenanceOutcomeSeverity;
import com.voltcanary.common.events.device.MaintenanceOutcomeSource;
import com.voltcanary.common.events.device.MaintenanceOutcomeType;
import java.time.Instant;
import java.util.UUID;

public record MaintenanceOutcomeSnapshot(
    UUID id,
    UUID accountId,
    UUID deviceId,
    UUID operationId,
    UUID maintenanceWindowId,
    Instant observedAt,
    Instant resolvedAt,
    MaintenanceOutcomeType outcomeType,
    String failureMode,
    String component,
    MaintenanceOutcomeSeverity severity,
    Integer downtimeMinutes,
    String technicianNotes,
    MaintenanceOutcomeSource source,
    double confidence,
    UUID createdBy,
    UUID updatedBy,
    Instant createdAt,
    Instant updatedAt,
    long version
) {}
