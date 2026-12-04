package com.voltcanary.device.dto;

import com.voltcanary.device.domain.MaintenancePolicy;
import jakarta.validation.constraints.Size;

public record CancelMaintenanceWindowRequest(
    @Size(max = MaintenancePolicy.MAX_CANCELLATION_REASON_CHARACTERS) String reason
) {}
