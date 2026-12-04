package com.voltcanary.device.dto;

import com.voltcanary.device.domain.MaintenancePolicy;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record MaintenanceOperationRequest(
    @NotNull @Size(max = MaintenancePolicy.MAX_TITLE_CHARACTERS) String title,
    @Size(max = MaintenancePolicy.MAX_DESCRIPTION_CHARACTERS) String description,
    @NotEmpty List<@NotNull UUID> deviceIds,
    @NotNull Instant startAt,
    @NotNull Instant endAt,
    Boolean suppressAlerts,
    Boolean excludeFromAnalytics,
    Boolean excludeFromMl
) {}
