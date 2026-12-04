package com.voltcanary.device.dto;

import com.voltcanary.device.domain.MaintenancePolicy;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public record MaintenanceWindowRequest(
    @NotNull @Size(max = MaintenancePolicy.MAX_TITLE_CHARACTERS) String title,
    @Size(max = MaintenancePolicy.MAX_DESCRIPTION_CHARACTERS) String description,
    @NotNull Instant startAt,
    @NotNull Instant endAt,
    Boolean suppressAlerts,
    Boolean excludeFromAnalytics,
    Boolean excludeFromMl
) {}
