package com.voltcanary.device.dto;

import com.voltcanary.common.events.device.MaintenanceOutcomeSeverity;
import com.voltcanary.common.events.device.MaintenanceOutcomeSource;
import com.voltcanary.common.events.device.MaintenanceOutcomeType;
import com.voltcanary.device.domain.MaintenanceOutcomePolicy;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public record MaintenanceOutcomeRequest(
    @NotNull UUID deviceId,
    UUID maintenanceWindowId,
    @NotNull Instant observedAt,
    Instant resolvedAt,
    @NotNull MaintenanceOutcomeType outcomeType,
    @Size(max = MaintenanceOutcomePolicy.MAX_FAILURE_MODE_CHARACTERS) String failureMode,
    @Size(max = MaintenanceOutcomePolicy.MAX_COMPONENT_CHARACTERS) String component,
    MaintenanceOutcomeSeverity severity,
    @Min(MaintenanceOutcomePolicy.MIN_DOWNTIME_MINUTES) Integer downtimeMinutes,
    @Size(max = MaintenanceOutcomePolicy.MAX_NOTES_CHARACTERS) String technicianNotes,
    MaintenanceOutcomeSource source,
    @DecimalMin("" + MaintenanceOutcomePolicy.MIN_CONFIDENCE)
    @DecimalMax("" + MaintenanceOutcomePolicy.MAX_CONFIDENCE)
    Double confidence
) {}
